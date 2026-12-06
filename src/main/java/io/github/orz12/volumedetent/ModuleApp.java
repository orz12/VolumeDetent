package io.github.orz12.volumedetent;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * 进程启动时登记一次框架服务。binder 可能早于界面到来，先留在这里。
 */
public final class ModuleApp extends Application {

    public interface ServiceListener {
        void onServiceChanged();
    }

    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static volatile XposedService sService;
    private static volatile ServiceListener sListener;

    public static XposedService service() {
        return sService;
    }

    public static void setListener(ServiceListener listener) {
        sListener = listener;
    }

    public static void clearListener(ServiceListener listener) {
        if (sListener == listener) {
            sListener = null;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(XposedService service) {
                sService = service;
                notifyListener();
            }

            @Override
            public void onServiceDied(XposedService service) {
                if (sService == service) {
                    sService = null;
                }
                notifyListener();
            }
        });
    }

    private static void notifyListener() {
        ServiceListener listener = sListener;
        if (listener != null) {
            sMain.post(listener::onServiceChanged);
        }
    }
}
