package ua.home.cameras;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.LocaleList;
import java.util.Locale;

public final class AppLanguage extends Application {
    static final String SYSTEM = "system";
    static final String[] TAGS = {SYSTEM, "en", "uk", "pl", "zh", "hi", "es", "ar", "ar-EG",
            "fr", "bn", "pt", "id", "ur", "mr", "de", "ja", "pcm"};
    static final String[] NAMES = {"", "English", "Українська", "Polski", "简体中文", "हिन्दी",
            "Español", "العربية الفصحى", "مصري", "Français", "বাংলা", "Português", "Bahasa Indonesia",
            "اردو", "मराठी", "Deutsch", "日本語", "Naijá Pidgin"};

    private static volatile Context localized;
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("language", MODE_PRIVATE);
    }
    static boolean chosen(Context context) { return prefs(context).contains("selection"); }
    static String selection(Context context) { return prefs(context).getString("selection", SYSTEM); }

    static Locale tvLocale(Context context) {
        Context app = context.getApplicationContext();
        Context systemContext = app != null ? app : context;
        LocaleList list = systemContext.getResources().getConfiguration().getLocales();
        for (int i = 0; i < list.size(); i++) {
            Locale candidate = list.get(i);
            String language = candidate.toLanguageTag().split("-")[0];
            if ("arz".equals(language) || ("ar".equals(language) && "EG".equals(candidate.getCountry())))
                return Locale.forLanguageTag("ar-EG");
            for (String tag : TAGS)
                if (tag.equals(language)) return Locale.forLanguageTag(tag);
        }
        return Locale.ENGLISH;
    }
    static Context wrap(Context base) {
        String tag = selection(base);
        Locale locale = SYSTEM.equals(tag) ? tvLocale(base) : Locale.forLanguageTag(tag);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        return base.createConfigurationContext(config);
    }
    static void select(Context context, String tag) {
        prefs(context).edit().putString("selection", tag).apply();
        localized = wrap(context.getApplicationContext());
    }
    static Locale locale() { return localized.getResources().getConfiguration().getLocales().get(0); }
    static String text(int id) { return localized.getString(id); }
    @Override public void onCreate() {
        super.onCreate();
        localized = wrap(this);
    }
    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        localized = wrap(this);
    }
}
