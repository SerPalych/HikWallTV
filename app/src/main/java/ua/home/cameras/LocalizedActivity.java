package ua.home.cameras;

import android.app.Activity;
import android.content.Context;
import java.util.Locale;

abstract class LocalizedActivity extends Activity {
    private Locale initialLocale;
    @Override protected void attachBaseContext(Context base) {
        Context localized = AppLanguage.wrap(base);
        initialLocale = localized.getResources().getConfiguration().getLocales().get(0);
        super.attachBaseContext(localized);
    }
    @Override protected void onRestart() {
        super.onRestart();
        if (!initialLocale.equals(AppLanguage.locale())) recreate();
    }
}
