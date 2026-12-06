package io.github.orz12.volumedetent;

/** 框架远程偏好里的档位配置。界面写入，system_server 只读。 */
final class RemoteConfig {

    static final String GROUP = "config";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_LEVELS = "levels";

    private RemoteConfig() {
    }
}
