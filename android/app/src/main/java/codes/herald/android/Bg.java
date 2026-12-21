package codes.herald.android;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Travail en arrière-plan, résultat rendu sur le fil UI (si l'activité vit encore). */
final class Bg {
    interface Work<T> {
        T run() throws Exception;
    }

    interface Done<T> {
        void accept(T value);
    }

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "herald-bg");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Bg() {}

    static <T> void run(Activity owner, Work<T> work, Done<T> ok, Done<Exception> fail) {
        POOL.execute(() -> {
            try {
                T value = work.run();
                MAIN.post(() -> {
                    if (alive(owner)) ok.accept(value);
                });
            } catch (Exception e) {
                MAIN.post(() -> {
                    if (alive(owner) && fail != null) fail.accept(e);
                });
            }
        });
    }

    static void main(Runnable r) {
        MAIN.post(r);
    }

    static void mainDelayed(Runnable r, long ms) {
        MAIN.postDelayed(r, ms);
    }

    static void cancel(Runnable r) {
        MAIN.removeCallbacks(r);
    }

    private static boolean alive(Activity a) {
        return a == null || !(a.isFinishing() || a.isDestroyed());
    }
}
