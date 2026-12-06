package io.github.orz12.volumedetent;

import android.content.SharedPreferences;
import android.media.AudioManager;
import android.util.SparseIntArray;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * 只改音乐流音量键的落点，不改档位上限。
 * 上限用 AudioService 里正在生效的值。按一次音量键，跳到列表里相邻的那一档。
 * 档位来自框架远程偏好，按键时只读内存里的快照。
 */
public final class VolumeStepModule extends XposedModule {

    private static final String TAG = "VolumeDetent";

    private static final int STREAM_MUSIC = AudioManager.STREAM_MUSIC;
    /** AudioService 内部索引 = 用户档位 × 10。 */
    private static final int STEP_UNIT = 10;
    private static final int DEVICE_OUT_DEFAULT = 0x40000000;

    private Field fStreamType;
    private Field fIndexMap;
    private Field fIndexMax;

    private SharedPreferences.OnSharedPreferenceChangeListener mPrefsListener;
    private volatile Config mConfig = fallback();

    @Override
    public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam param) {
        log(4, TAG, "system_server starting");
        try {
            ClassLoader cl = param.getClassLoader();
            Class<?> vss = Class.forName(
                    "com.android.server.audio.AudioService$VolumeStreamState", false, cl);
            fStreamType = field(vss, "mStreamType");
            fIndexMap = field(vss, "mIndexMap");
            fIndexMax = field(vss, "mIndexMax");
            Method adjustIndex = vss.getDeclaredMethod(
                    "adjustIndex", int.class, int.class, String.class, boolean.class);
            adjustIndex.setAccessible(true);
            try {
                deoptimize(adjustIndex);
            } catch (Throwable t) {
                log(5, TAG, "deoptimize adjustIndex failed: " + t);
            }
            hook(adjustIndex)
                    .setPriority(XposedInterface.PRIORITY_HIGHEST)
                    .intercept(this::onAdjustIndex);
            log(4, TAG, "volume key hook installed, system max left unchanged");
        } catch (Throwable t) {
            log(6, TAG, "install hook failed", t);
        }
        watchRemoteConfig();
    }

    private Object onAdjustIndex(XposedInterface.Chain chain) throws Throwable {
        Object[] replaced = null;
        try {
            replaced = replacementArgs(chain);
        } catch (Throwable t) {
            log(5, TAG, "adjustIndex rewrite failed", t);
        }
        if (replaced == null) {
            return chain.proceed();
        }
        return chain.proceed(replaced);
    }

    /** 返回 null 表示沿用系统原步进。 */
    private Object[] replacementArgs(XposedInterface.Chain chain) throws Throwable {
        Object rawStep = chain.getArg(0);
        if (!(rawStep instanceof Integer)) {
            return null;
        }
        int step = (Integer) rawStep;
        if (step == 0) {
            return null;
        }
        Config cfg = mConfig;
        if (!cfg.enabled) {
            return null;
        }
        Object self = chain.getThisObject();
        if (fStreamType.getInt(self) != STREAM_MUSIC) {
            return null;
        }
        Object mapObj = fIndexMap.get(self);
        if (!(mapObj instanceof SparseIntArray)) {
            return null;
        }
        SparseIntArray map = (SparseIntArray) mapObj;
        int device = (Integer) chain.getArg(1);
        int cur = map.get(device, Integer.MIN_VALUE);
        if (cur == Integer.MIN_VALUE) {
            cur = map.get(DEVICE_OUT_DEFAULT, 0);
        }
        int indexMax = fIndexMax.getInt(self);
        if (indexMax <= 0) {
            return null;
        }
        int unit = indexMax >= STEP_UNIT * 20 && indexMax % STEP_UNIT == 0 ? STEP_UNIT : 1;
        int userMax = indexMax / unit;
        int curUser = (int) Math.round(cur / (double) unit);
        int[] levels = cfg.levels.length == 0 ? Levels.recommended(userMax) : cfg.levels;
        int targetUser = Levels.adjacent(curUser, step, levels, userMax);
        int newStep = targetUser * unit - cur;
        if (newStep == step) {
            return null;
        }
        log(4, TAG, "key " + curUser + " -> " + targetUser
                + " (step " + step + " -> " + newStep + ", max " + userMax + ")");
        return new Object[]{newStep, device, chain.getArg(2), chain.getArg(3)};
    }

    private void watchRemoteConfig() {
        try {
            if ((getFrameworkProperties() & XposedInterface.PROP_CAP_REMOTE) == 0) {
                log(5, TAG, "remote preferences unavailable");
                return;
            }
            SharedPreferences prefs = getRemotePreferences(RemoteConfig.GROUP);
            mConfig = read(prefs);
            mPrefsListener = (p, key) -> mConfig = read(p);
            prefs.registerOnSharedPreferenceChangeListener(mPrefsListener);
            log(4, TAG, "remote config ready, enabled=" + mConfig.enabled);
        } catch (Throwable t) {
            log(6, TAG, "watch remote config failed", t);
        }
    }

    private Config read(SharedPreferences prefs) {
        Config cfg = fallback();
        try {
            cfg.enabled = prefs.getInt(RemoteConfig.KEY_ENABLED, 1) != 0;
            cfg.levels = Levels.parse(prefs.getString(RemoteConfig.KEY_LEVELS, ""), 0);
        } catch (Throwable t) {
            log(5, TAG, "read remote config failed: " + t);
        }
        return cfg;
    }

    private static Config fallback() {
        Config cfg = new Config();
        cfg.enabled = true;
        cfg.levels = new int[0];
        return cfg;
    }

    private static Field field(Class<?> cls, String name) throws NoSuchFieldException {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static final class Config {
        boolean enabled;
        int[] levels;
    }
}
