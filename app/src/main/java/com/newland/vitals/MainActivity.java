package com.newland.vitals;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private TextView tvStatus;
    private TextView tvRecordCount;
    private TextView tvDebugInfo;

    private EditText etScanFallback;
    private EditText etSeqNo;
    private EditText etName;
    private EditText etGender;
    private EditText etAge;
    private EditText etSystolic;
    private EditText etDiastolic;
    private EditText etHeartRate;

    private ScanConfig scanConfig;
    private VitalsDbHelper dbHelper;

    private boolean isReceiverRegistered = false;
    private String lastRawBarcode = "";
    private String lastBarcodeType = "";
    private String lastBarcodeTypeName = "";
    private String lastSource = "--";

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
            String source;
            if (!isBlank(barcode1)) {
                finalBarcode = barcode1.trim();
                source = barcode1Key;
            } else if (!isBlank(barcode2)) {
                finalBarcode = barcode2.trim();
                source = barcode2Key;
            } else {
                tvStatus.setText("收到广播但条码为空");
                tvStatus.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.statusWarn));
                updateDebugInfo("无有效条码", "", "", expectedAction);
                return;
            }

            String typeVal = readExtraAsString(intent, typeKey);
            String typeNameVal = readExtraAsString(intent, typeNameKey);

            handleScannedBarcode(finalBarcode, typeVal, typeNameVal, source);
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
        updateDebugInfo("--", "", "", "--");
        focusScanFallback();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerScanReceiver();
        updateDebugInfo(lastRawBarcode.isEmpty() ? "--" : lastRawBarcode,
                lastBarcodeType, lastBarcodeTypeName, lastSource);
    }

    @Override
    protected void onPause() {
        unregisterScanReceiver();
        super.onPause();
    }

    private void initViews() {
        tvStatus = findViewById(R.id.tvStatus);
        tvRecordCount = findViewById(R.id.tvRecordCount);
        tvDebugInfo = findViewById(R.id.tvDebugInfo);

        etScanFallback = findViewById(R.id.etScanFallback);
        etSeqNo = findViewById(R.id.etSeqNo);
        etName = findViewById(R.id.etName);
        etGender = findViewById(R.id.etGender);
        etAge = findViewById(R.id.etAge);
        etSystolic = findViewById(R.id.etSystolic);
        etDiastolic = findViewById(R.id.etDiastolic);
        etHeartRate = findViewById(R.id.etHeartRate);
    }

    private void bindEvents() {
        // Fallback keyboard-wedge / direct-fill Enter handler
        etScanFallback.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_NEXT
                    || actionId == EditorInfo.IME_ACTION_GO) {
                consumeFallbackInput();
                return true;
            }
            return false;
        });

        etScanFallback.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                consumeFallbackInput();
                return true;
            }
            return false;
        });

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

        Button btnSaveNext = findViewById(R.id.btnSaveNext);
        Button btnExportCsv = findViewById(R.id.btnExportCsv);
        Button btnSettings = findViewById(R.id.btnSettings);

        btnSaveNext.setOnClickListener(v -> saveAndNext());
        btnExportCsv.setOnClickListener(v -> exportAndShareCsv());
        btnSettings.setOnClickListener(v -> {
            Intent intent = new Intent(MainActivity.this, SettingsActivity.class);
            startActivity(intent);
        });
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

    private void consumeFallbackInput() {
        String text = etScanFallback.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        etScanFallback.setText("");
        handleScannedBarcode(text, "", "模拟键盘", "直接填充兜底");
    }

    private void handleScannedBarcode(String barcode, String typeVal,
                                      String typeNameVal, String source) {
        lastRawBarcode = barcode;
        lastBarcodeType = typeVal == null ? "" : typeVal;
        lastBarcodeTypeName = typeNameVal == null ? "" : typeNameVal;
        lastSource = source == null ? "--" : source;

        ScanParser.ParseResult result = ScanParser.parse(barcode);

        etSeqNo.setText(result.seqNo);
        etName.setText(result.name);
        etGender.setText(result.gender);
        etAge.setText(result.age);

        if (result.matchedFourFields) {
            tvStatus.setText("已扫码并解析 4 项，请录入体征");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
        } else {
            tvStatus.setText("不足 4 段，原串已填入序号");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusWarn));
        }

        updateDebugInfo(barcode, lastBarcodeType, lastBarcodeTypeName, lastSource);

        // Move cursor straight to systolic blood pressure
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
            Toast.makeText(this, "请先扫码或至少填写序号/姓名", Toast.LENGTH_SHORT).show();
            focusScanFallback();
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
        focusScanFallback();

        if (csvOk) {
            tvStatus.setText("保存成功（SQLite + CSV），请扫下一条");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
            Toast.makeText(this, "已保存并准备下一条", Toast.LENGTH_SHORT).show();
        } else {
            tvStatus.setText("数据库已保存，CSV 追加失败（可稍后导出）");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusWarn));
            Toast.makeText(this, "数据库已保存，CSV 写入异常", Toast.LENGTH_SHORT).show();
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
        etScanFallback.setText("");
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
        lastSource = "--";
        updateDebugInfo("--", "", "", "--");
    }

    private void focusScanFallback() {
        etScanFallback.requestFocus();
    }

    private void refreshRecordCount() {
        int count = dbHelper.getRecordCount();
        tvRecordCount.setText("已保存：" + count + " 条");
    }

    private void updateDebugInfo(String raw, String typeVal, String typeNameVal, String source) {
        String typeDisplay;
        if (TextUtils.isEmpty(typeVal) && TextUtils.isEmpty(typeNameVal)) {
            typeDisplay = "--";
        } else if (TextUtils.isEmpty(typeVal)) {
            typeDisplay = typeNameVal;
        } else if (TextUtils.isEmpty(typeNameVal)) {
            typeDisplay = typeVal;
        } else {
            typeDisplay = typeNameVal + " (" + typeVal + ")";
        }

        String info = "广播监听中：" + scanConfig.getAction()
                + "\n码制：" + typeDisplay
                + " | 来源：" + (TextUtils.isEmpty(source) ? "--" : source);
        if (!TextUtils.isEmpty(raw) && !"--".equals(raw)) {
            info += "\n原文：" + raw;
        }
        tvDebugInfo.setText(info);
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

    private String getTrimmed(EditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString().trim();
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
