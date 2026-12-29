package com.newland.vitals;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private ScrollView scrollView;
    private LinearLayout firstScreenContainer;

    private TextView tvClock;
    private TextView tvStatus;
    private TextView tvRecordCount;

    private DpadAwareEditText etSeqNo;
    private DpadAwareEditText etName;
    private DpadAwareEditText etGender;
    private DpadAwareEditText etAge;
    private DpadAwareEditText etSystolic;
    private DpadAwareEditText etDiastolic;
    private DpadAwareEditText etHeartRate;
    private Button btnSaveNext;
    private View[] focusOrder;

    private DpadAwareEditText etSearchKeyword;
    private Button btnSearch;
    private Button btnExportCsv;
    private Button btnDeleteRecord;
    private TextView tvSearchEmpty;
    private LinearLayout llSearchResults;

    private ScanConfig scanConfig;
    private VitalsDbHelper dbHelper;

    private boolean isReceiverRegistered = false;
    private String lastRawBarcode = "";
    private String lastBarcodeType = "";
    private String lastBarcodeTypeName = "";
    private long lastScanTimeMs = 0L;
    private long lastEnterJumpMs = 0L;
    private final Runnable focusSystolicRunnable = new Runnable() {
        @Override
        public void run() {
            if (etSystolic != null) {
                etSystolic.requestFocus();
                Editable editable = etSystolic.getText();
                if (editable != null) {
                    etSystolic.setSelection(editable.length());
                }
            }
        }
    };

    // History navigation state (-1 = new record mode)
    private List<VitalRecord> historyList = new ArrayList<>();
    private int historyIndex = -1;
    private long editingRecordId = -1;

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

        // Stretch firstScreenContainer to fill the visible ScrollView height
        // so the search/export/settings section stays completely below the fold.
        scrollView.post(() -> {
            int height = scrollView.getHeight();
            if (height > 0 && firstScreenContainer != null) {
                firstScreenContainer.setMinimumHeight(height);
            }
        });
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

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();

        // Always let physical digits, numpad digits, and backspace pass straight through
        if (DpadAwareEditText.isDigitOrBackspace(keyCode)) {
            return super.dispatchKeyEvent(event);
        }

        // Physical UP/DOWN switch focus; LEFT/RIGHT switch history records unconditionally.
        // Return true on BOTH ACTION_DOWN and ACTION_UP so ScrollView/EditText never steal them.
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                handleDpadKey(keyCode);
            }
            return true;
        }

        return super.dispatchKeyEvent(event);
    }

    private void handleDpadKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            moveVerticalFocus(keyCode);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            navigateHistory(-1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            navigateHistory(1);
        }
    }

    private void moveVerticalFocus(int keyCode) {
        if (focusOrder == null || focusOrder.length == 0) {
            return;
        }
        View current = getCurrentFocus();
        int currentIndex = -1;
        for (int i = 0; i < focusOrder.length; i++) {
            if (focusOrder[i] == current) {
                currentIndex = i;
                break;
            }
        }

        int targetIndex;
        if (currentIndex == -1) {
            // Default to systolic blood pressure when nothing in the list is focused
            targetIndex = 4; // etSystolic
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            targetIndex = Math.min(currentIndex + 1, focusOrder.length - 1);
        } else {
            targetIndex = Math.max(currentIndex - 1, 0);
        }

        View target = focusOrder[targetIndex];
        if (target instanceof Button) {
            hideKeyboard(current);
            target.requestFocus();
        } else if (target instanceof EditText) {
            focusViewAtEnd((EditText) target);
        } else {
            target.requestFocus();
        }

        // Auto-scroll so the newly focused widget is always clearly visible
        if (targetIndex <= 7) {
            // First screen controls (etSeqNo .. btnSaveNext)
            scrollView.smoothScrollTo(0, 0);
        } else {
            // Below-the-fold controls (etSearchKeyword .. btnDeleteRecord)
            final View scrollTarget = target;
            scrollTarget.post(() -> {
                Rect rect = new Rect(
                        0,
                        -dpToPx(12),
                        scrollTarget.getWidth(),
                        scrollTarget.getHeight() + dpToPx(24)
                );
                scrollTarget.requestRectangleOnScreen(rect, false);
            });
        }
    }

    private void navigateHistory(int delta) {
        historyList = dbHelper.getAllRecords();
        if (historyList.isEmpty()) {
            Toast.makeText(this, "暂无历史记录", Toast.LENGTH_SHORT).show();
            return;
        }

        if (historyIndex == -1) {
            if (delta < 0) {
                historyIndex = historyList.size() - 1;
            } else {
                // Already in new-record mode
                return;
            }
        } else {
            int nextIndex = historyIndex + delta;
            if (nextIndex < 0) {
                Toast.makeText(this, "已是最早一条记录", Toast.LENGTH_SHORT).show();
                return;
            }
            if (nextIndex >= historyList.size()) {
                // Stepping past the newest record returns to blank new-record mode
                historyIndex = -1;
                editingRecordId = -1;
                clearFormFieldsOnly();
                tvStatus.setText("等待扫码");
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
                return;
            }
            historyIndex = nextIndex;
        }

        VitalRecord record = historyList.get(historyIndex);
        editingRecordId = record.id;
        lastRawBarcode = nonEmpty(record.rawBarcode, "");
        lastBarcodeType = nonEmpty(record.barcodeType, "");
        lastBarcodeTypeName = nonEmpty(record.barcodeTypeName, "");

        etSeqNo.setText(nonEmpty(record.seqNo, ""));
        etName.setText(nonEmpty(record.name, ""));
        etGender.setText(nonEmpty(record.gender, ""));
        etAge.setText(nonEmpty(record.age, ""));
        etSystolic.setText(nonEmpty(record.systolic, ""));
        etDiastolic.setText(nonEmpty(record.diastolic, ""));
        etHeartRate.setText(nonEmpty(record.heartRate, ""));

        tvStatus.setText("历史 " + (historyIndex + 1) + "/" + historyList.size());
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.colorPrimary));

        // Focus systolic smoothly so user can review/edit quickly
        focusViewAtEnd(etSystolic);
    }

    private void initViews() {
        scrollView = findViewById(R.id.scrollView);
        firstScreenContainer = findViewById(R.id.firstScreenContainer);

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
        btnSaveNext = findViewById(R.id.btnSaveNext);

        etSearchKeyword = findViewById(R.id.etSearchKeyword);
        btnSearch = findViewById(R.id.btnSearch);
        btnExportCsv = findViewById(R.id.btnExportCsv);
        btnDeleteRecord = findViewById(R.id.btnDeleteRecord);
        tvSearchEmpty = findViewById(R.id.tvSearchEmpty);
        llSearchResults = findViewById(R.id.llSearchResults);

        focusOrder = new View[]{
                etSeqNo,
                etName,
                etGender,
                etAge,
                etSystolic,
                etDiastolic,
                etHeartRate,
                btnSaveNext,
                etSearchKeyword,
                btnSearch,
                btnExportCsv,
                btnDeleteRecord
        };

        // Guard against Newland IME swallowing DPAD keys before Activity sees them
        DpadAwareEditText.OnDpadKeyListener dpadListener = this::handleDpadKey;
        etSeqNo.setOnDpadKeyListener(dpadListener);
        etName.setOnDpadKeyListener(dpadListener);
        etGender.setOnDpadKeyListener(dpadListener);
        etAge.setOnDpadKeyListener(dpadListener);
        etSystolic.setOnDpadKeyListener(dpadListener);
        etDiastolic.setOnDpadKeyListener(dpadListener);
        etHeartRate.setOnDpadKeyListener(dpadListener);
        etSearchKeyword.setOnDpadKeyListener(dpadListener);
    }

    private void bindEvents() {
        // Real-time validation coloring for vitals
        attachVitalWatcher(etSystolic, 90, 139, 40, 250);
        attachVitalWatcher(etDiastolic, 60, 89, 30, 180);
        attachVitalWatcher(etHeartRate, 50, 120, 30, 220);

        // Strict Enter flow: 收缩压 -> 舒张压 -> 心率 -> 保存按钮
        bindEnterJump(etSystolic, etDiastolic);
        bindEnterJump(etDiastolic, etHeartRate);
        bindEnterJump(etHeartRate, btnSaveNext);

        // Pressing Enter / DPAD Center while Save button is focused triggers save
        btnSaveNext.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                    || keyCode == KeyEvent.KEYCODE_DPAD_CENTER)) {
                saveAndNext();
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

        btnSaveNext.setOnClickListener(v -> saveAndNext());
        btnSearch.setOnClickListener(v -> {
            performSearch();
            hideKeyboard(etSearchKeyword);
        });
        btnSearch.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                    || keyCode == KeyEvent.KEYCODE_DPAD_CENTER)) {
                performSearch();
                hideKeyboard(etSearchKeyword);
                return true;
            }
            return false;
        });
        btnExportCsv.setOnClickListener(v -> exportAndShareCsv());
        btnExportCsv.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                    || keyCode == KeyEvent.KEYCODE_DPAD_CENTER)) {
                exportAndShareCsv();
                return true;
            }
            return false;
        });
        btnDeleteRecord.setOnClickListener(v -> confirmDeleteCurrentRecord());
        btnDeleteRecord.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                    || keyCode == KeyEvent.KEYCODE_DPAD_CENTER)) {
                confirmDeleteCurrentRecord();
                return true;
            }
            return false;
        });
    }

    private void bindEnterJump(EditText from, View to) {
        from.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_NEXT
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || isEnterKey(event)) {
                return performEnterJump(v, to);
            }
            return false;
        });

        from.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                return performEnterJump(v, to);
            }
            return false;
        });
    }

    private boolean performEnterJump(View from, View to) {
        long now = android.os.SystemClock.uptimeMillis();
        // Guard 1: ignore trailing Enter/CR suffix sent right after a scanner broadcast
        if (now - lastScanTimeMs < 200L) {
            return true;
        }
        // Guard 2: prevent onKeyListener + onEditorActionListener double-jumping 2 fields
        if (now - lastEnterJumpMs < 100L) {
            return true;
        }
        lastEnterJumpMs = now;
        if (to == btnSaveNext) {
            hideKeyboard(from);
        }
        to.requestFocus();
        return true;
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
        lastScanTimeMs = android.os.SystemClock.uptimeMillis();
        // New scan always enters new-record mode
        historyIndex = -1;
        editingRecordId = -1;

        lastRawBarcode = barcode;
        lastBarcodeType = typeVal == null ? "" : typeVal;
        lastBarcodeTypeName = typeNameVal == null ? "" : typeNameVal;

        ScanParser.ParseResult result = ScanParser.parse(barcode);

        etSeqNo.setText(result.seqNo);
        etName.setText(result.name);
        etGender.setText(result.gender);
        etAge.setText(result.age);

        // Clear vitals when scanning a new person so stale values are never saved
        etSystolic.setText("");
        etDiastolic.setText("");
        etHeartRate.setText("");

        if (result.matchedFourFields) {
            tvStatus.setText("已扫码");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
        } else {
            tvStatus.setText("不足4段，已填序号");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusWarn));
        }

        // Guarantee cursor lands on systolic blood pressure after scan
        focusSystolic();
    }

    private void focusSystolic() {
        View focused = getCurrentFocus();
        if (focused != null && focused != etSystolic) {
            focused.clearFocus();
        }
        etSystolic.removeCallbacks(focusSystolicRunnable);
        etSystolic.postDelayed(focusSystolicRunnable, 100L);
    }

    private void focusViewAtEnd(EditText editText) {
        editText.post(() -> {
            editText.requestFocus();
            Editable editable = editText.getText();
            if (editable != null) {
                editText.setSelection(editable.length());
            }
        });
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

        boolean isUpdate = editingRecordId > 0;
        boolean dbOk;
        if (isUpdate) {
            record.id = editingRecordId;
            dbOk = dbHelper.updateRecord(record) > 0;
        } else {
            dbOk = dbHelper.insertRecord(record) > 0;
        }

        if (!dbOk) {
            Toast.makeText(this, "写入本地数据库失败", Toast.LENGTH_SHORT).show();
            return;
        }

        boolean csvOk = true;
        try {
            if (isUpdate) {
                CsvExporter.exportAllFromDb(this, dbHelper);
            } else {
                CsvExporter.appendRecord(this, record);
            }
        } catch (IOException e) {
            csvOk = false;
        }

        historyIndex = -1;
        editingRecordId = -1;
        historyList = dbHelper.getAllRecords();

        refreshRecordCount();
        clearFormFieldsOnly();
        hideKeyboard(getCurrentFocus());
        scrollView.scrollTo(0, 0);
        focusSystolic();

        if (csvOk) {
            tvStatus.setText("已保存，等待扫码");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
            Toast.makeText(this, isUpdate ? "已更新记录" : "保存成功", Toast.LENGTH_SHORT).show();
        } else {
            tvStatus.setText("库已存，CSV异常");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusWarn));
            Toast.makeText(this, "数据库已保存，CSV 写入失败", Toast.LENGTH_SHORT).show();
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
            item.setClickable(true);
            item.setFocusable(true);
            item.setOnClickListener(v -> loadRecordIntoForm(r));
            llSearchResults.addView(item);
        }
    }

    private void loadRecordIntoForm(VitalRecord record) {
        historyList = dbHelper.getAllRecords();
        historyIndex = -1;
        for (int i = 0; i < historyList.size(); i++) {
            if (historyList.get(i).id == record.id) {
                historyIndex = i;
                break;
            }
        }
        editingRecordId = record.id;
        lastRawBarcode = nonEmpty(record.rawBarcode, "");
        lastBarcodeType = nonEmpty(record.barcodeType, "");
        lastBarcodeTypeName = nonEmpty(record.barcodeTypeName, "");

        etSeqNo.setText(nonEmpty(record.seqNo, ""));
        etName.setText(nonEmpty(record.name, ""));
        etGender.setText(nonEmpty(record.gender, ""));
        etAge.setText(nonEmpty(record.age, ""));
        etSystolic.setText(nonEmpty(record.systolic, ""));
        etDiastolic.setText(nonEmpty(record.diastolic, ""));
        etHeartRate.setText(nonEmpty(record.heartRate, ""));

        if (historyIndex >= 0) {
            tvStatus.setText("历史 " + (historyIndex + 1) + "/" + historyList.size());
        } else {
            tvStatus.setText("已载入记录");
        }
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.colorPrimary));
        scrollView.smoothScrollTo(0, 0);
        focusViewAtEnd(etSystolic);
    }

    private void confirmDeleteCurrentRecord() {
        if (editingRecordId <= 0) {
            Toast.makeText(this, "当前没有可删除的已保存记录", Toast.LENGTH_SHORT).show();
            return;
        }

        String seqNo = getTrimmed(etSeqNo);
        String name = getTrimmed(etName);
        String targetInfo = "序号：" + nonEmpty(seqNo, "-") + "  姓名：" + nonEmpty(name, "-");

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("确认删除")
                .setMessage("确定要删除当前这条记录吗？\n" + targetInfo)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, which) -> deleteCurrentRecord())
                .show();

        Button positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button negativeBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        int padH = dpToPx(16);
        int padV = dpToPx(6);
        int gap = dpToPx(8);

        if (negativeBtn != null) {
            negativeBtn.setBackgroundResource(R.drawable.btn_secondary);
            negativeBtn.setTextColor(ContextCompat.getColor(this, R.color.colorPrimary));
            negativeBtn.setPadding(padH, padV, padH, padV);
            negativeBtn.setFocusable(true);
            negativeBtn.setFocusableInTouchMode(true);
            LinearLayout.LayoutParams negLp = (LinearLayout.LayoutParams) negativeBtn.getLayoutParams();
            if (negLp != null) {
                negLp.setMarginEnd(gap);
                negativeBtn.setLayoutParams(negLp);
            }
        }

        if (positiveBtn != null) {
            positiveBtn.setBackgroundResource(R.drawable.btn_primary);
            positiveBtn.setTextColor(ContextCompat.getColor(this, R.color.textWhite));
            positiveBtn.setPadding(padH, padV, padH, padV);
            positiveBtn.setFocusable(true);
            positiveBtn.setFocusableInTouchMode(true);
            positiveBtn.post(positiveBtn::requestFocus);
        }
    }

    private void deleteCurrentRecord() {
        long targetId = editingRecordId;
        int deleted = dbHelper.deleteRecord(targetId);
        if (deleted <= 0) {
            Toast.makeText(this, "删除失败，记录可能已不存在", Toast.LENGTH_SHORT).show();
            return;
        }

        try {
            CsvExporter.exportAllFromDb(this, dbHelper);
        } catch (IOException ignored) {
            // DB already updated; next export will regenerate CSV
        }

        historyIndex = -1;
        editingRecordId = -1;
        historyList = dbHelper.getAllRecords();

        refreshRecordCount();
        clearFormFieldsOnly();
        hideKeyboard(getCurrentFocus());
        scrollView.scrollTo(0, 0);
        focusSystolic();

        tvStatus.setText("等待扫码");
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
        Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();

        // Refresh search results if a search keyword is currently visible
        if (!getTrimmed(etSearchKeyword).isEmpty()) {
            performSearch();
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

    private void clearFormFieldsOnly() {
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
