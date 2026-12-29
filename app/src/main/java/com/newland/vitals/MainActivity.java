package com.newland.vitals;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private TextView tvClock;
    private TextView tvStatus;
    private TextView tvRecordCount;

    private EditText etSeqNo;
    private EditText etName;
    private EditText etGender;
    private EditText etAge;
    private EditText etSystolic;
    private EditText etDiastolic;
    private EditText etHeartRate;

    private EditText etSearchKeyword;
    private TextView tvSearchEmpty;
    private LinearLayout llSearchResults;

    private ScanConfig scanConfig;
    private VitalsDbHelper dbHelper;

    private boolean isReceiverRegistered = false;
    private String lastRawBarcode = "";
    private String lastBarcodeType = "";
    private String lastBarcodeTypeName = "";

    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);
    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
            if (tvClock != null) {
                tvClock.setText(clockFormat.format(new Date()));
            }
            clockHandler.postDelayed(this, 1000L);
        }
    };

    private final BroadcastReceiver scanReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || scanConfig == null) {
                return;
            }
            String expectedAction = scanConfig.getAction();
            if (!expectedAction.equals(intent.getAction())) {
                return;
            }

            String barcode1Key = scanConfig.getExtraBarcode1();
            String barcode2Key = scanConfig.getExtraBarcode2();
            String typeKey = scanConfig.getExtraType();
            String typeNameKey = scanConfig.getExtraTypeName();

            String barcode1 = intent.getStringExtra(barcode1Key);
            String barcode2 = intent.getStringExtra(barcode2Key);

            String finalBarcode;
            if (!isBlank(barcode1)) {
                finalBarcode = barcode1.trim();
            } else if (!isBlank(barcode2)) {
                finalBarcode = barcode2.trim();
            } else {
                tvStatus.setText("条码为空");
                tvStatus.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.statusWarn));
                return;
            }

            String typeVal = readExtraAsString(intent, typeKey);
            String typeNameVal = readExtraAsString(intent, typeNameKey);

            handleScannedBarcode(finalBarcode, typeVal, typeNameVal);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        scanConfig = new ScanConfig(this);
        dbHelper = new VitalsDbHelper(this);

        initViews();
        bindEvents();
        refreshRecordCount();
        tvClock.setText(clockFormat.format(new Date()));
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerScanReceiver();
        clockHandler.removeCallbacks(clockRunnable);
        clockHandler.post(clockRunnable);
    }

    @Override
    protected void onPause() {
        clockHandler.removeCallbacks(clockRunnable);
        unregisterScanReceiver();
        super.onPause();
    }

    private void initViews() {
        tvClock = findViewById(R.id.tvClock);
        tvStatus = findViewById(R.id.tvStatus);
        tvRecordCount = findViewById(R.id.tvRecordCount);

        etSeqNo = findViewById(R.id.etSeqNo);
        etName = findViewById(R.id.etName);
        etGender = findViewById(R.id.etGender);
        etAge = findViewById(R.id.etAge);
        etSystolic = findViewById(R.id.etSystolic);
        etDiastolic = findViewById(R.id.etDiastolic);
        etHeartRate = findViewById(R.id.etHeartRate);

        etSearchKeyword = findViewById(R.id.etSearchKeyword);
        tvSearchEmpty = findViewById(R.id.tvSearchEmpty);
        llSearchResults = findViewById(R.id.llSearchResults);
    }

    private void bindEvents() {
        // Real-time validation coloring for vitals
        attachVitalWatcher(etSystolic, 90, 139, 40, 250);
        attachVitalWatcher(etDiastolic, 60, 89, 30, 180);
        attachVitalWatcher(etHeartRate, 50, 120, 30, 220);

        // Vital field Enter navigation
        etSystolic.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_NEXT || isEnterKey(event)) {
                etDiastolic.requestFocus();
                return true;
            }
            return false;
        });

        etDiastolic.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_NEXT || isEnterKey(event)) {
                etHeartRate.requestFocus();
                return true;
            }
            return false;
        });

        etHeartRate.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || isEnterKey(event)) {
                hideKeyboard(v);
                return true;
            }
            return false;
        });

        // Search input Enter handler
        etSearchKeyword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || isEnterKey(event)) {
                performSearch();
                hideKeyboard(v);
                return true;
            }
            return false;
        });

        Button btnSaveNext = findViewById(R.id.btnSaveNext);
        Button btnSearch = findViewById(R.id.btnSearch);
        Button btnExportCsv = findViewById(R.id.btnExportCsv);
        Button btnSettings = findViewById(R.id.btnSettings);

        btnSaveNext.setOnClickListener(v -> saveAndNext());
        btnSearch.setOnClickListener(v -> {
            performSearch();
            hideKeyboard(etSearchKeyword);
        });
        btnExportCsv.setOnClickListener(v -> exportAndShareCsv());
        btnSettings.setOnClickListener(v -> {
            Intent intent = new Intent(MainActivity.this, SettingsActivity.class);
            startActivity(intent);
        });
    }

    private void attachVitalWatcher(EditText editText,
                                    int normalMin, int normalMax,
                                    int hardMin, int hardMax) {
        editText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                applyVitalValidationStyle(editText, s.toString().trim(),
                        normalMin, normalMax, hardMin, hardMax);
            }
        });
    }

    private void applyVitalValidationStyle(EditText editText, String text,
                                           int normalMin, int normalMax,
                                           int hardMin, int hardMax) {
        if (text.isEmpty()) {
            editText.setTextColor(ContextCompat.getColor(this, R.color.textPrimary));
            editText.setBackgroundResource(R.drawable.bg_input);
            return;
        }
        try {
            int value = Integer.parseInt(text);
            if (value < hardMin || value > hardMax) {
                editText.setTextColor(ContextCompat.getColor(this, R.color.statusDanger));
                editText.setBackgroundResource(R.drawable.bg_input_danger);
            } else if (value < normalMin || value > normalMax) {
                editText.setTextColor(ContextCompat.getColor(this, R.color.statusWarn));
                editText.setBackgroundResource(R.drawable.bg_input_warn);
            } else {
                editText.setTextColor(ContextCompat.getColor(this, R.color.textPrimary));
                editText.setBackgroundResource(R.drawable.bg_input);
            }
        } catch (NumberFormatException e) {
            editText.setTextColor(ContextCompat.getColor(this, R.color.statusDanger));
            editText.setBackgroundResource(R.drawable.bg_input_danger);
        }
    }

    private void registerScanReceiver() {
        if (isReceiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter(scanConfig.getAction());
        ContextCompat.registerReceiver(this, scanReceiver, filter, ContextCompat.RECEIVER_EXPORTED);
        isReceiverRegistered = true;
    }

    private void unregisterScanReceiver() {
        if (!isReceiverRegistered) {
            return;
        }
        try {
            unregisterReceiver(scanReceiver);
        } catch (IllegalArgumentException ignored) {
            // Receiver was already unregistered
        }
        isReceiverRegistered = false;
    }

    private void handleScannedBarcode(String barcode, String typeVal, String typeNameVal) {
        lastRawBarcode = barcode;
        lastBarcodeType = typeVal == null ? "" : typeVal;
        lastBarcodeTypeName = typeNameVal == null ? "" : typeNameVal;

        ScanParser.ParseResult result = ScanParser.parse(barcode);

        etSeqNo.setText(result.seqNo);
        etName.setText(result.name);
        etGender.setText(result.gender);
        etAge.setText(result.age);

        if (result.matchedFourFields) {
            tvStatus.setText("已扫码");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
        } else {
            tvStatus.setText("不足4段，已填序号");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusWarn));
        }

        // Move focus straight to systolic blood pressure
        etSystolic.requestFocus();
    }

    private void saveAndNext() {
        String seqNo = getTrimmed(etSeqNo);
        String name = getTrimmed(etName);
        String gender = getTrimmed(etGender);
        String age = getTrimmed(etAge);
        String systolic = getTrimmed(etSystolic);
        String diastolic = getTrimmed(etDiastolic);
        String heartRate = getTrimmed(etHeartRate);

        if (seqNo.isEmpty() && name.isEmpty()) {
            Toast.makeText(this, "请先扫码或填写序号/姓名", Toast.LENGTH_SHORT).show();
            return;
        }

        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        VitalRecord record = new VitalRecord(
                seqNo,
                name,
                gender,
                age,
                systolic,
                diastolic,
                heartRate,
                lastRawBarcode,
                lastBarcodeType,
                lastBarcodeTypeName,
                now
        );

        long rowId = dbHelper.insertRecord(record);
        if (rowId <= 0) {
            Toast.makeText(this, "写入本地数据库失败", Toast.LENGTH_SHORT).show();
            return;
        }

        boolean csvOk = true;
        try {
            CsvExporter.appendRecord(this, record);
        } catch (IOException e) {
            csvOk = false;
        }

        refreshRecordCount();
        clearForm();
        hideKeyboard(getCurrentFocus());

        if (csvOk) {
            tvStatus.setText("已保存，等待扫码");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
            Toast.makeText(this, "保存成功", Toast.LENGTH_SHORT).show();
        } else {
            tvStatus.setText("库已存，CSV异常");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusWarn));
            Toast.makeText(this, "数据库已保存，CSV 追加失败", Toast.LENGTH_SHORT).show();
        }
    }

    private void performSearch() {
        String keyword = getTrimmed(etSearchKeyword);
        llSearchResults.removeAllViews();

        if (keyword.isEmpty()) {
            tvSearchEmpty.setVisibility(View.VISIBLE);
            tvSearchEmpty.setText("请输入序号或姓名后点击搜索");
            return;
        }

        List<VitalRecord> results = dbHelper.searchRecords(keyword);
        if (results.isEmpty()) {
            tvSearchEmpty.setVisibility(View.VISIBLE);
            tvSearchEmpty.setText("未找到匹配记录：" + keyword);
            return;
        }

        tvSearchEmpty.setVisibility(View.VISIBLE);
        tvSearchEmpty.setText("找到 " + results.size() + " 条记录（最新在前）：");

        int padH = dpToPx(8);
        int padV = dpToPx(6);
        int marginBottom = dpToPx(6);

        for (VitalRecord r : results) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setBackgroundResource(R.drawable.bg_debug_strip);
            item.setPadding(padH, padV, padH, padV);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = marginBottom;
            item.setLayoutParams(lp);

            TextView tvPerson = new TextView(this);
            String personLine = nonEmpty(r.seqNo, "-")
                    + "  " + nonEmpty(r.name, "-");
            if (!TextUtils.isEmpty(r.gender) || !TextUtils.isEmpty(r.age)) {
                personLine += "  (" + nonEmpty(r.gender, "-") + " " + nonEmpty(r.age, "-") + "岁)";
            }
            tvPerson.setText(personLine);
            tvPerson.setTextColor(ContextCompat.getColor(this, R.color.textPrimary));
            tvPerson.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvPerson.getPaint().setFakeBoldText(true);

            TextView tvVitals = new TextView(this);
            String vitalsLine = "血压 " + nonEmpty(r.systolic, "-") + "/" + nonEmpty(r.diastolic, "-")
                    + " mmHg   心率 " + nonEmpty(r.heartRate, "-") + " 次/分";
            tvVitals.setText(vitalsLine);
            tvVitals.setTextColor(ContextCompat.getColor(this, R.color.colorPrimary));
            tvVitals.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);

            TextView tvTime = new TextView(this);
            tvTime.setText("保存时间：" + nonEmpty(r.createdAt, "-"));
            tvTime.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
            tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);

            item.addView(tvPerson);
            item.addView(tvVitals);
            item.addView(tvTime);
            llSearchResults.addView(item);
        }
    }

    private void exportAndShareCsv() {
        int count = dbHelper.getRecordCount();
        if (count == 0) {
            Toast.makeText(this, "暂无已保存的记录", Toast.LENGTH_SHORT).show();
            return;
        }

        try {
            File csvFile = CsvExporter.exportAllFromDb(this, dbHelper);
            Uri uri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    csvFile
            );

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("text/csv");
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.putExtra(Intent.EXTRA_SUBJECT, "体征录入数据导出");
            shareIntent.putExtra(Intent.EXTRA_TEXT, "共 " + count + " 条记录：" + csvFile.getName());
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            startActivity(Intent.createChooser(shareIntent, "导出/分享 CSV"));
        } catch (Exception e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void clearForm() {
        etSeqNo.setText("");
        etName.setText("");
        etGender.setText("");
        etAge.setText("");
        etSystolic.setText("");
        etDiastolic.setText("");
        etHeartRate.setText("");

        lastRawBarcode = "";
        lastBarcodeType = "";
        lastBarcodeTypeName = "";

        View focused = getCurrentFocus();
        if (focused != null) {
            focused.clearFocus();
        }
    }

    private void refreshRecordCount() {
        int count = dbHelper.getRecordCount();
        tvRecordCount.setText("已存 " + count + " 条");
    }

    private String readExtraAsString(Intent intent, String key) {
        Bundle extras = intent.getExtras();
        if (extras == null || !extras.containsKey(key)) {
            return "";
        }
        Object obj = extras.get(key);
        return obj == null ? "" : String.valueOf(obj);
    }

    private boolean isEnterKey(KeyEvent event) {
        return event != null
                && event.getAction() == KeyEvent.ACTION_DOWN
                && (event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                || event.getKeyCode() == KeyEvent.KEYCODE_NUMPAD_ENTER);
    }

    private void hideKeyboard(View view) {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && view != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private String getTrimmed(EditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString().trim();
    }

    private String nonEmpty(String value, String fallback) {
        return (value == null || value.trim().isEmpty()) ? fallback : value.trim();
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
