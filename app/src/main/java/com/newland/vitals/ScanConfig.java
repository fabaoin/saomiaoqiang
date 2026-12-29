package com.newland.vitals;

import android.content.Context;
import android.content.SharedPreferences;

public class ScanConfig {

    private static final String PREF_NAME = "newland_scan_config";

    public static final String DEFAULT_ACTION = "nlscan.action.SCANNER_RESULT";
    public static final String DEFAULT_EXTRA_BARCODE1 = "SCAN_BARCODE1";
    public static final String DEFAULT_EXTRA_BARCODE2 = "SCAN_BARCODE2";
    public static final String DEFAULT_EXTRA_TYPE = "SCAN_BARCODE_TYPE";
    public static final String DEFAULT_EXTRA_TYPE_NAME = "SCAN_BARCODE_TYPE_NAME";

    private static final String KEY_ACTION = "action";
    private static final String KEY_EXTRA_BARCODE1 = "extra_barcode1";
    private static final String KEY_EXTRA_BARCODE2 = "extra_barcode2";
    private static final String KEY_EXTRA_TYPE = "extra_type";
    private static final String KEY_EXTRA_TYPE_NAME = "extra_type_name";

    private final SharedPreferences prefs;

    public ScanConfig(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public String getAction() {
        return getNonEmpty(KEY_ACTION, DEFAULT_ACTION);
    }

    public String getExtraBarcode1() {
        return getNonEmpty(KEY_EXTRA_BARCODE1, DEFAULT_EXTRA_BARCODE1);
    }

    public String getExtraBarcode2() {
        return getNonEmpty(KEY_EXTRA_BARCODE2, DEFAULT_EXTRA_BARCODE2);
    }

    public String getExtraType() {
        return getNonEmpty(KEY_EXTRA_TYPE, DEFAULT_EXTRA_TYPE);
    }

    public String getExtraTypeName() {
        return getNonEmpty(KEY_EXTRA_TYPE_NAME, DEFAULT_EXTRA_TYPE_NAME);
    }

    public void save(String action, String extraBarcode1, String extraBarcode2,
                     String extraType, String extraTypeName) {
        prefs.edit()
                .putString(KEY_ACTION, safeTrim(action, DEFAULT_ACTION))
                .putString(KEY_EXTRA_BARCODE1, safeTrim(extraBarcode1, DEFAULT_EXTRA_BARCODE1))
                .putString(KEY_EXTRA_BARCODE2, safeTrim(extraBarcode2, DEFAULT_EXTRA_BARCODE2))
                .putString(KEY_EXTRA_TYPE, safeTrim(extraType, DEFAULT_EXTRA_TYPE))
                .putString(KEY_EXTRA_TYPE_NAME, safeTrim(extraTypeName, DEFAULT_EXTRA_TYPE_NAME))
                .apply();
    }

    public void resetDefaults() {
        save(DEFAULT_ACTION, DEFAULT_EXTRA_BARCODE1, DEFAULT_EXTRA_BARCODE2,
                DEFAULT_EXTRA_TYPE, DEFAULT_EXTRA_TYPE_NAME);
    }

    private String getNonEmpty(String key, String fallback) {
        String value = prefs.getString(key, fallback);
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }
        return value.trim();
    }

    private String safeTrim(String value, String fallback) {
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }
        return value.trim();
    }
}
