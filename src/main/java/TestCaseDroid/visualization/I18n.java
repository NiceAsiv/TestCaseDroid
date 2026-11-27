package TestCaseDroid.visualization;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lightweight, zero-restart Chinese / English localization registry for the
 * TestCaseDroid Swing Workbench.
 */
public final class I18n {

    public enum Lang {
        ZH,
        EN
    }

    private static volatile Lang currentLang = Lang.ZH;
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private I18n() {
    }

    public static Lang getLang() {
        return currentLang;
    }

    public static boolean isZh() {
        return currentLang == Lang.ZH;
    }

    public static void setLang(Lang lang) {
        if (lang != null && lang != currentLang) {
            currentLang = lang;
            for (Runnable listener : listeners) {
                listener.run();
            }
        }
    }

    public static void toggleLang() {
        setLang(currentLang == Lang.ZH ? Lang.EN : Lang.ZH);
    }

    public static void addListener(Runnable listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public static void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    /** Convenience inline bilingual selector: {@code I18n.t("中文", "English")}. */
    public static String t(String zh, String en) {
        return currentLang == Lang.ZH ? zh : en;
    }
}
