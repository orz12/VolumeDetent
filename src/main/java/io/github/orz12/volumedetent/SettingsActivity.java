package io.github.orz12.volumedetent;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

import io.github.libxposed.service.HookedTarget;
import io.github.libxposed.service.XposedService;

/**
 * 档位列表在按下按钮时写入框架远程偏好。提示按这次操作的结果来写。
 */
public class SettingsActivity extends Activity {

    private static final long VOLUME_POLL_MS = 200L;

    /** 与启动图标底色 res/values/colors.xml icon_bg 相同。 */
    private static final int COLOR_PRIMARY = 0xFF6750A4;
    private static final int COLOR_PAGE = 0xFFF6F2FA;
    private static final int COLOR_CARD = 0xFFFFFFFF;
    private static final int COLOR_FIELD = 0xFFFFFFFF;
    private static final int COLOR_TONAL = 0xFFEADDFF;
    private static final int COLOR_ON_TONAL = 0xFF4F378B;
    private static final int COLOR_TEXT = 0xFF1D1B20;
    private static final int COLOR_TEXT_SECONDARY = 0xFF49454F;
    private static final int COLOR_HINT = 0xFF79747E;
    private static final int COLOR_OUTLINE = 0xFFD3C8E0;
    private static final int COLOR_SUCCESS = 0xFF1B7F3A;
    private static final int COLOR_ERROR = 0xFFB3261E;
    private static final int RADIUS_DP = 16;
    /** 系统框架在作用域和进程名里都叫 system。见 libxposed 作用域说明。 */
    private static final String SCOPE_SYSTEM = "system";
    private static final int SYSTEM_UID = 1000;
    private static final String REPO_URL = "https://github.com/orz12/VolumeDetent";

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mVolumePoll = new Runnable() {
        @Override
        public void run() {
            refreshVolume();
            mHandler.postDelayed(this, VOLUME_POLL_MS);
        }
    };
    private final ModuleApp.ServiceListener mServiceListener = this::onServiceChanged;

    private EditText mLevels;
    private TextView mVolume;
    private TextView mPercent;
    private TextView mConfirm;
    private TextView mKeyMode;
    private AudioManager mAudio;
    private boolean mPolling;
    private boolean mLevelsLoaded;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mAudio = getSystemService(AudioManager.class);

        int pad = dp(20);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(COLOR_PAGE);
        page.setClipChildren(false);
        page.setClipToPadding(false);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setClipChildren(false);
        scroll.setBackgroundColor(COLOR_PAGE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView footer = footerNote();
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        footerParams.leftMargin = pad;
        footerParams.rightMargin = pad;
        footerParams.bottomMargin = pad;
        page.addView(footer, footerParams);

        setContentView(page);
        applySystemBars();
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0;
            int bottom = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                top = sys.top;
                bottom = sys.bottom;
            }
            root.setPadding(pad, pad + top, pad, pad);
            footerParams.bottomMargin = pad + bottom;
            footer.setLayoutParams(footerParams);
            return insets;
        });

        TextView title = new TextView(this);
        title.setText("音量键档位配置");
        title.setTextSize(24);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(COLOR_TEXT);
        title.setLetterSpacing(0.01f);
        root.addView(title);

        LinearLayout status = card();
        TextView volumeLabel = bodyText();
        volumeLabel.setText("当前媒体音量");
        volumeLabel.setTextSize(15);
        volumeLabel.setTextColor(COLOR_HINT);
        status.addView(volumeLabel);

        LinearLayout volumeRow = new LinearLayout(this);
        volumeRow.setOrientation(LinearLayout.HORIZONTAL);
        volumeRow.setGravity(Gravity.CENTER_VERTICAL);
        mVolume = bodyText();
        mVolume.setTextSize(20);
        mVolume.setTextColor(COLOR_TEXT);
        mVolume.setSingleLine(true);
        mVolume.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        volumeRow.addView(mVolume, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        mPercent = bodyText();
        mPercent.setTextSize(18);
        mPercent.setTextColor(COLOR_TEXT_SECONDARY);
        mPercent.setSingleLine(true);
        mPercent.setGravity(Gravity.END);
        mPercent.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        volumeRow.addView(mPercent);
        status.addView(volumeRow, gapTop(2));

        mConfirm = bodyText();
        mConfirm.setTextSize(14);
        mConfirm.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mConfirm.setVisibility(View.GONE);
        status.addView(mConfirm, gapTop(6));

        mKeyMode = bodyText();
        mKeyMode.setTextSize(15);
        status.addView(mKeyMode, gapTop(4));
        root.addView(status, gapTop(16));

        TextView label = bodyText();
        label.setText("音量档位配置");
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setTextColor(COLOR_TEXT);
        root.addView(label, gapTop(22));

        mLevels = new EditText(this);
        mLevels.setTextSize(16);
        mLevels.setTextColor(COLOR_TEXT);
        mLevels.setHintTextColor(COLOR_HINT);
        mLevels.setMinLines(3);
        mLevels.setGravity(Gravity.TOP | Gravity.START);
        mLevels.setLineSpacing(dp(2), 1f);
        styleField(mLevels);
        mLevels.setImeOptions(EditorInfo.IME_ACTION_DONE);
        showRecommended();
        root.addView(mLevels, gapTop(8));

        TextView hint = bodyText();
        hint.setText("用逗号分隔档位值，超过上限会忽略。\n音量滑动条不受档位约束。\n首次重启/软重启后生效，生效期间可随时修改档位。");
        hint.setTextSize(13);
        hint.setTextColor(COLOR_HINT);
        hint.setLineSpacing(dp(2), 1f);
        root.addView(hint, gapTop(10));

        Button save = button("保存自定义配置", ButtonRole.TONAL);
        save.setOnClickListener(v -> saveCustom(mLevels.getText().toString(), "保存成功"));
        root.addView(save, buttonParams(20));

        Button recommend = button("一键使用推荐方案", ButtonRole.PRIMARY);
        recommend.setOnClickListener(v -> {
            String text = Levels.formatSpaced(Levels.recommended(currentMax()));
            mLevels.setText(text);
            saveCustom(text, "使用推荐方案成功");
        });
        root.addView(recommend, buttonParams(10));

        Button system = button("恢复系统默认档位", ButtonRole.OUTLINE);
        system.setOnClickListener(v -> restoreSystem());
        root.addView(system, buttonParams(10));

        refreshVolume();
        ModuleApp.setListener(mServiceListener);
        onServiceChanged();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!mPolling) {
            mPolling = true;
            mHandler.post(mVolumePoll);
        }
        refreshKeyMode();
    }

    @Override
    protected void onPause() {
        mPolling = false;
        mHandler.removeCallbacks(mVolumePoll);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ModuleApp.clearListener(mServiceListener);
        super.onDestroy();
    }

    private void onServiceChanged() {
        if (!mLevelsLoaded && ModuleApp.service() != null) {
            mLevelsLoaded = true;
            loadLevels();
        }
        refreshKeyMode();
    }

    /** 还读不到已存档位时，输入框先显示推荐方案。 */
    private void showRecommended() {
        mLevels.setText(Levels.formatSpaced(Levels.recommended(currentMax())));
    }

    private void loadLevels() {
        SharedPreferences prefs = prefsOrNull();
        if (prefs == null) {
            showRecommended();
            return;
        }
        String stored = prefs.getString(RemoteConfig.KEY_LEVELS, "");
        int max = currentMax();
        int[] levels = stored == null || stored.trim().isEmpty()
                ? Levels.recommended(max)
                : Levels.parse(stored, max);
        if (levels.length == 0) {
            levels = Levels.recommended(max);
        }
        mLevels.setText(Levels.formatSpaced(levels));
    }

    private void saveCustom(String raw, String okText) {
        int max = currentMax();
        int[] levels = Levels.parse(raw, max);
        if (levels.length == 0) {
            showResult("没有落在当前上限内的档位", false);
            return;
        }
        String normalized = Levels.format(levels);
        mLevels.setText(Levels.formatSpaced(levels));
        sendConfig(1, normalized, okText);
    }

    /**
     * 关掉自定义跳档，音量键回到系统自己的步进。
     * 输入框里的列表保留，再点保存就会重新套用。
     */
    private void restoreSystem() {
        sendConfig(0, null, "恢复系统默认档位成功");
    }

    private void sendConfig(int enabled, String levelsOrNull, String okText) {
        XposedService service = ModuleApp.service();
        if (service == null) {
            showResult("LSP 框架未连接", false);
            refreshKeyMode();
            return;
        }
        try {
            SharedPreferences.Editor editor = service.getRemotePreferences(RemoteConfig.GROUP)
                    .edit()
                    .putInt(RemoteConfig.KEY_ENABLED, enabled);
            if (levelsOrNull != null) {
                editor.putString(RemoteConfig.KEY_LEVELS, levelsOrNull);
            }
            if (editor.commit()) {
                showResult(okText, true);
            } else {
                showResult("没有写入框架", false);
            }
        } catch (Throwable t) {
            showResult("没有写入框架：" + t.getMessage(), false);
        }
        refreshKeyMode();
    }

    private void refreshVolume() {
        int max = currentMax();
        int cur = mAudio == null ? 0 : mAudio.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (cur < 0) {
            cur = 0;
        }
        String percent = max <= 0
                ? "0.00"
                : String.format(Locale.US, "%.2f", cur * 100.0 / max);
        mVolume.setText(cur + " / " + max);
        mPercent.setText(percent + "%");
    }

    private void showResult(String text, boolean ok) {
        mConfirm.setText(text);
        mConfirm.setTextColor(ok ? COLOR_SUCCESS : COLOR_ERROR);
        mConfirm.setVisibility(View.VISIBLE);
        toast(text);
    }

    private void refreshKeyMode() {
        XposedService service = ModuleApp.service();
        if (service == null) {
            showStatus("LSP 框架未连接", COLOR_ERROR);
            return;
        }
        boolean scoped;
        boolean loaded;
        try {
            List<String> scope = service.getScope();
            scoped = scope != null && scope.contains(SCOPE_SYSTEM);
            loaded = scoped && systemLoaded(service.getRunningTargets());
        } catch (Throwable t) {
            showStatus("获取 LSP 框架作用域失败", COLOR_ERROR);
            return;
        }
        if (!scoped) {
            showStatus("作用域未勾选系统框架", COLOR_ERROR);
            return;
        }
        if (!loaded) {
            showStatus("未 hook 系统框架，重启/软重启后生效", COLOR_ON_TONAL);
            return;
        }
        if (readEnabled() != 0) {
            showStatus("模式：自定义档位", COLOR_TEXT_SECONDARY);
        } else {
            showStatus("模式：系统默认", COLOR_TEXT_SECONDARY);
        }
    }

    /** 进程名 system，或 uid 1000。getProcessName 只作诊断，uid 用来兜住名称差异。 */
    private static boolean systemLoaded(List<HookedTarget> targets) {
        if (targets == null) {
            return false;
        }
        for (HookedTarget target : targets) {
            if (target == null) {
                continue;
            }
            if (SCOPE_SYSTEM.equals(target.getProcessName()) || target.getUid() == SYSTEM_UID) {
                return true;
            }
        }
        return false;
    }

    private void showStatus(String text, int color) {
        mKeyMode.setText(text);
        mKeyMode.setTextColor(color);
    }

    private int readEnabled() {
        SharedPreferences prefs = prefsOrNull();
        if (prefs == null) {
            return 1;
        }
        try {
            return prefs.getInt(RemoteConfig.KEY_ENABLED, 1);
        } catch (Throwable t) {
            return 1;
        }
    }

    private SharedPreferences prefsOrNull() {
        XposedService service = ModuleApp.service();
        if (service == null) {
            return null;
        }
        try {
            return service.getRemotePreferences(RemoteConfig.GROUP);
        } catch (Throwable t) {
            return null;
        }
    }

    private int currentMax() {
        if (mAudio == null) {
            return 0;
        }
        return mAudio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
    }

    private TextView footerNote() {
        String version = versionName();
        String repoLead = "Github 仓库：";
        SpannableString text = new SpannableString(repoLead + REPO_URL + "\nv" + version);
        text.setSpan(new ClickableSpan() {
            @Override
            public void onClick(View widget) {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)));
            }

            @Override
            public void updateDrawState(TextPaint paint) {
                paint.setColor(COLOR_PRIMARY);
            }
        }, repoLead.length(), repoLead.length() + REPO_URL.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        TextView note = bodyText();
        note.setText(text);
        note.setTextSize(13);
        note.setGravity(Gravity.CENTER);
        note.setLineSpacing(dp(3), 1f);
        note.setMovementMethod(LinkMovementMethod.getInstance());
        note.setHighlightColor(0x336750A4);
        return note;
    }

    private String versionName() {
        try {
            String name = packageInfo().versionName;
            if (name != null && !name.isEmpty()) {
                return name;
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        return "";
    }

    private android.content.pm.PackageInfo packageInfo() throws PackageManager.NameNotFoundException {
        if (Build.VERSION.SDK_INT >= 33) {
            return getPackageManager().getPackageInfo(
                    getPackageName(), PackageManager.PackageInfoFlags.of(0));
        }
        return packageInfoLegacy();
    }

    @SuppressWarnings("deprecation")
    private android.content.pm.PackageInfo packageInfoLegacy() throws PackageManager.NameNotFoundException {
        return getPackageManager().getPackageInfo(getPackageName(), 0);
    }

    private TextView bodyText() {
        TextView tv = new TextView(this);
        tv.setTextSize(15);
        tv.setTextColor(COLOR_TEXT_SECONDARY);
        return tv;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int inset = dp(16);
        card.setPadding(inset, inset, inset, inset);
        float radius = dp(RADIUS_DP);
        card.setBackground(shape(COLOR_CARD, 0, radius));
        card.setElevation(dp(2));
        roundClip(card, radius);
        tintShadow(card, 0x1A6750A4, 0x246750A4);
        return card;
    }

    private void styleField(EditText field) {
        float radius = dp(RADIUS_DP);
        GradientDrawable background = shape(COLOR_FIELD, COLOR_OUTLINE, radius);
        field.setBackground(background);
        int inset = dp(14);
        field.setPadding(inset, inset, inset, inset);
        field.setOnFocusChangeListener((v, hasFocus) -> background.setStroke(
                hasFocus ? dp(2) : Math.max(1, dp(1)),
                hasFocus ? COLOR_PRIMARY : COLOR_OUTLINE));
        if (Build.VERSION.SDK_INT >= 29) {
            GradientDrawable cursor = new GradientDrawable();
            cursor.setShape(GradientDrawable.RECTANGLE);
            cursor.setColor(COLOR_PRIMARY);
            cursor.setSize(Math.max(2, dp(2)), dp(22));
            field.setTextCursorDrawable(cursor);
        }
    }

    private Button button(String text, ButtonRole role) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);

        float radius = dp(RADIUS_DP);
        int fill;
        int textColor;
        int stroke;
        int ripple;
        float elevation;
        if (role == ButtonRole.PRIMARY) {
            fill = COLOR_PRIMARY;
            textColor = 0xFFFFFFFF;
            stroke = 0;
            ripple = 0x40FFFFFF;
            elevation = dp(5);
        } else if (role == ButtonRole.TONAL) {
            fill = COLOR_TONAL;
            textColor = COLOR_ON_TONAL;
            stroke = 0;
            ripple = 0x336750A4;
            elevation = dp(1);
        } else {
            fill = COLOR_CARD;
            textColor = COLOR_TEXT_SECONDARY;
            stroke = COLOR_OUTLINE;
            ripple = 0x226750A4;
            elevation = 0f;
        }
        button.setTextColor(textColor);
        button.setBackground(ripple(fill, stroke, ripple, radius));
        button.setElevation(elevation);
        roundClip(button, radius);
        if (role == ButtonRole.PRIMARY) {
            tintShadow(button, 0x666750A4, 0xB36750A4);
        } else if (role == ButtonRole.TONAL) {
            tintShadow(button, 0x146750A4, 0x226750A4);
        }
        return button;
    }

    private GradientDrawable shape(int fill, int stroke, float radiusPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(radiusPx);
        drawable.setColor(fill);
        if (stroke != 0) {
            drawable.setStroke(Math.max(1, dp(1)), stroke);
        }
        return drawable;
    }

    private RippleDrawable ripple(int fill, int stroke, int ripple, float radiusPx) {
        return new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(fill, stroke, radiusPx),
                shape(0xFFFFFFFF, 0, radiusPx));
    }

    private void roundClip(View view, float radiusPx) {
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View outlined, Outline outline) {
                outline.setRoundRect(0, 0, outlined.getWidth(), outlined.getHeight(), radiusPx);
            }
        });
        view.setClipToOutline(true);
    }

    private void tintShadow(View view, int ambient, int spot) {
        if (Build.VERSION.SDK_INT >= 28) {
            view.setOutlineAmbientShadowColor(ambient);
            view.setOutlineSpotShadowColor(spot);
        }
    }

    private void applySystemBars() {
        getWindow().setBackgroundDrawable(new ColorDrawable(COLOR_PAGE));
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            setLegacySystemBarIcons();
        }
        if (Build.VERSION.SDK_INT < 35) {
            setLegacyBarColors();
        }
    }

    @SuppressWarnings("deprecation")
    private void setLegacySystemBarIcons() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    /** Android 15 起改由窗口背景铺到系统栏后面，旧接口只留给更早的系统。 */
    @SuppressWarnings("deprecation")
    private void setLegacyBarColors() {
        getWindow().setStatusBarColor(COLOR_PAGE);
        getWindow().setNavigationBarColor(COLOR_PAGE);
    }

    private enum ButtonRole {
        PRIMARY, TONAL, OUTLINE
    }

    private LinearLayout.LayoutParams gapTop(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(dp);
        return lp;
    }

    private LinearLayout.LayoutParams buttonParams(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(topDp);
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
