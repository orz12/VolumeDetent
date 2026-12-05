package io.github.volumedetent;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

import io.github.libxposed.service.XposedService;

/**
 * 档位列表在按下按钮时写入框架远程偏好。提示按这次操作的结果来写。
 */
public class SettingsActivity extends Activity {

    private static final long VOLUME_POLL_MS = 200L;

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
    private TextView mConfirm;
    private TextView mKeyMode;
    private AudioManager mAudio;
    private boolean mPolling;
    private boolean mLevelsLoaded;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mAudio = getSystemService(AudioManager.class);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0;
            int bottom = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime());
                top = sys.top;
                bottom = sys.bottom;
            }
            root.setPadding(pad, pad + top, pad, pad + bottom);
            return insets;
        });

        TextView title = new TextView(this);
        title.setText("音量键档位");
        title.setTextSize(24);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(0xFF1D1B20);
        root.addView(title);

        mVolume = bodyText();
        mVolume.setTextSize(20);
        mVolume.setTextColor(0xFF1D1B20);
        root.addView(mVolume, gapTop(12));

        mConfirm = bodyText();
        mConfirm.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(mConfirm, gapTop(8));

        mKeyMode = bodyText();
        root.addView(mKeyMode, gapTop(4));

        TextView label = bodyText();
        label.setText("音量档位配置");
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setTextColor(0xFF1D1B20);
        root.addView(label, gapTop(20));

        mLevels = new EditText(this);
        mLevels.setTextSize(16);
        mLevels.setMinLines(3);
        mLevels.setGravity(Gravity.TOP);
        mLevels.setBackgroundColor(0xFFF3EDF7);
        mLevels.setPadding(dp(12), dp(12), dp(12), dp(12));
        mLevels.setImeOptions(EditorInfo.IME_ACTION_DONE);
        root.addView(mLevels, gapTop(8));

        TextView hint = bodyText();
        hint.setText("用逗号分开。大于当前上限的数字会去掉。使用音量界面的滑条控制不受档位约束。");
        hint.setTextSize(13);
        root.addView(hint, gapTop(8));

        Button save = button("保存");
        save.setOnClickListener(v -> saveCustom(mLevels.getText().toString(), "保存成功"));
        root.addView(save, gapTop(16));

        Button recommend = button("使用推荐方案");
        recommend.setOnClickListener(v -> {
            String text = Levels.formatSpaced(Levels.recommended(currentMax()));
            mLevels.setText(text);
            saveCustom(text, "使用推荐方案成功");
        });
        root.addView(recommend, gapTop(8));

        Button system = button("恢复系统默认档位");
        system.setOnClickListener(v -> restoreSystem());
        root.addView(system, gapTop(8));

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

    private void loadLevels() {
        SharedPreferences prefs = prefsOrNull();
        if (prefs == null) {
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
            showResult("框架未连接", false);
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
        mVolume.setText("当前 " + cur + " / " + max + " · " + percent + "%");
    }

    private void showResult(String text, boolean ok) {
        mConfirm.setText(text);
        mConfirm.setTextColor(ok ? 0xFF1B7F3A : 0xFFB3261E);
        toast(text);
    }

    private void refreshKeyMode() {
        if (ModuleApp.service() == null) {
            mKeyMode.setText("当前模式：框架未连接");
            return;
        }
        if (readEnabled() != 0) {
            mKeyMode.setText("当前模式：自定义档位");
        } else {
            mKeyMode.setText("当前模式：系统默认");
        }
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

    private TextView bodyText() {
        TextView tv = new TextView(this);
        tv.setTextSize(15);
        tv.setTextColor(0xFF49454F);
        return tv;
    }

    private Button button(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        return button;
    }

    private LinearLayout.LayoutParams gapTop(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(dp);
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
