package com.termux.app.fragments.settings.termux;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Keep;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceDataStore;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import com.termux.R;
import com.termux.shared.logger.Logger;
import com.termux.shared.termux.settings.preferences.TermuxAppSharedPreferences;
import com.termux.shared.termux.settings.preferences.TermuxPreferenceConstants.TERMUX_APP;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

@Keep
public class TerminalViewPreferencesFragment extends PreferenceFragmentCompat {

    private static final String LOG_TAG = "TerminalViewPreferencesFragment";
    private static final String WALLPAPER_FILE_NAME = "terminal_wallpaper";

    private final ActivityResultLauncher<String> mWallpaperPickerLauncher = registerForActivityResult(
        new ActivityResultContracts.GetContent(), this::onWallpaperSelected);

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Context context = getContext();
        if (context == null) return;

        PreferenceManager preferenceManager = getPreferenceManager();
        preferenceManager.setPreferenceDataStore(TerminalViewPreferencesDataStore.getInstance(context));

        setPreferencesFromResource(R.xml.termux_terminal_view_preferences, rootKey);

        Preference selectPreference = findPreference(TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH + "_select");
        if (selectPreference != null) {
            selectPreference.setOnPreferenceClickListener(preference -> {
                try {
                    mWallpaperPickerLauncher.launch("image/*");
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(context, R.string.termux_terminal_view_wallpaper_select_error,
                        Toast.LENGTH_LONG).show();
                }
                return true;
            });
        }

        Preference clearPreference = findPreference(TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH + "_clear");
        if (clearPreference != null) {
            clearPreference.setOnPreferenceClickListener(preference -> {
                clearWallpaper(context);
                return true;
            });
        }

        updateWallpaperSummaries(context);
    }

    private void onWallpaperSelected(@Nullable Uri uri) {
        Context context = getContext();
        if (context == null || uri == null) return;

        File destination = new File(context.getFilesDir(), WALLPAPER_FILE_NAME);
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             OutputStream output = new FileOutputStream(destination)) {
            if (input == null) throw new java.io.IOException("Could not open the selected image");

            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);

            TerminalViewPreferencesDataStore dataStore = TerminalViewPreferencesDataStore.getInstance(context);
            dataStore.putString(TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH, destination.getAbsolutePath());
            dataStore.putBoolean(TERMUX_APP.KEY_TERMINAL_WALLPAPER_ENABLED, true);

            updateWallpaperSummaries(context);
            Toast.makeText(context, R.string.termux_terminal_view_wallpaper_select_success, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Logger.logStackTraceWithMessage(LOG_TAG, "Failed to load wallpaper image", e);
            Toast.makeText(context, R.string.termux_terminal_view_wallpaper_select_error, Toast.LENGTH_LONG).show();
        }
    }

    private void clearWallpaper(Context context) {
        TerminalViewPreferencesDataStore dataStore = TerminalViewPreferencesDataStore.getInstance(context);
        String path = dataStore.getString(TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH, null);
        if (path != null && !new File(path).delete()) {
            Logger.logError(LOG_TAG, "Failed to delete wallpaper file \"" + path + "\"");
        }

        dataStore.putString(TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH, "");
        dataStore.putBoolean(TERMUX_APP.KEY_TERMINAL_WALLPAPER_ENABLED, false);

        updateWallpaperSummaries(context);
    }

    private void updateWallpaperSummaries(Context context) {
        String path = TerminalViewPreferencesDataStore.getInstance(context)
            .getString(TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH, null);

        Preference selectPreference = findPreference(TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH + "_select");
        if (selectPreference != null) {
            selectPreference.setSummary(path == null
                ? getString(R.string.termux_terminal_view_wallpaper_select_summary)
                : new File(path).getName());
        }

        Preference clearPreference = findPreference(TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH + "_clear");
        if (clearPreference != null) clearPreference.setEnabled(path != null);
    }

}

class TerminalViewPreferencesDataStore extends PreferenceDataStore {

    private final TermuxAppSharedPreferences mPreferences;

    private static TerminalViewPreferencesDataStore mInstance;

    private TerminalViewPreferencesDataStore(Context context) {
        mPreferences = TermuxAppSharedPreferences.build(context, true);
    }

    public static synchronized TerminalViewPreferencesDataStore getInstance(Context context) {
        if (mInstance == null) {
            mInstance = new TerminalViewPreferencesDataStore(context);
        }
        return mInstance;
    }


    @Override
    public void putBoolean(String key, boolean value) {
        if (mPreferences == null) return;
        if (key == null) return;

        switch (key) {
            case "terminal_margin_adjustment":
                mPreferences.setTerminalMarginAdjustment(value);
                break;
            case TERMUX_APP.KEY_TERMINAL_WALLPAPER_ENABLED:
                mPreferences.setTerminalWallpaperEnabled(value);
                break;
            default:
                break;
        }
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
        if (mPreferences == null) return false;

        switch (key) {
            case "terminal_margin_adjustment":
                return mPreferences.isTerminalMarginAdjustmentEnabled();
            case TERMUX_APP.KEY_TERMINAL_WALLPAPER_ENABLED:
                return mPreferences.isTerminalWallpaperEnabled();
            default:
                return false;
        }
    }

    @Override
    public void putString(String key, String value) {
        if (mPreferences == null || key == null) return;

        if (TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH.equals(key))
            mPreferences.setTerminalWallpaperPath(value);
    }

    @Override
    public String getString(String key, String defValue) {
        if (mPreferences == null) return defValue;

        if (TERMUX_APP.KEY_TERMINAL_WALLPAPER_PATH.equals(key)) {
            String path = mPreferences.getTerminalWallpaperPath();
            return path == null ? defValue : path;
        }
        return defValue;
    }

    @Override
    public void putInt(String key, int value) {
        if (mPreferences == null || key == null) return;

        switch (key) {
            case TERMUX_APP.KEY_TERMINAL_WALLPAPER_BRIGHTNESS:
                mPreferences.setTerminalWallpaperBrightness(value);
                break;
            case TERMUX_APP.KEY_TERMINAL_WALLPAPER_BLUR:
                mPreferences.setTerminalWallpaperBlur(value);
                break;
            default:
                break;
        }
    }

    @Override
    public int getInt(String key, int defValue) {
        if (mPreferences == null) return defValue;

        switch (key) {
            case TERMUX_APP.KEY_TERMINAL_WALLPAPER_BRIGHTNESS:
                return mPreferences.getTerminalWallpaperBrightness();
            case TERMUX_APP.KEY_TERMINAL_WALLPAPER_BLUR:
                return mPreferences.getTerminalWallpaperBlur();
            default:
                return defValue;
        }
    }

}
