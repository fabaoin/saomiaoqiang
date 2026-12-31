package com.newland.vitals;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_WRITE_STORAGE = 1001;

    private ScrollView scrollView;
    private LinearLayout firstScreenContainer;

    private TextView tvStatus;
    private TextView tvRecordCount;

    private DpadAwareEditText etSeqNo;
    private DpadAwareEditText etGender;
    private DpadAwareEditText etName;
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
    private long lastScanKeyDownMs = 0L;
    private long lastEnterJumpMs = 0L;

    // History navigation state (-1 = new record / draft mode)
    private List<VitalRecord> historyList = new ArrayList<>();
    private int historyIndex = -1;
    private long editingRecordId = -1;
    private VitalRecord loadedHistorySnapshot = null;

    // Draft preserved across DPAD left/right history browsing
    private boolean hasDraft = false;
    private VitalRecord draftRecord = null;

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

            // Record scan timestamp immediately BEFORE checking hasAnyPatientData()/showing dialog,
            // so any trailing Enter/CR suffix or synthesized click can NEVER trigger Save.
            lastScanTimeMs = SystemClock.uptimeMillis();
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

        // Stretch firstScreenContainer to fill the visible ScrollView height
        // so Save + hint stay pinned at the bottom and vital rows expand proportionally.
        scrollView.post(() -> {
            int height = scrollView.getHeight();
            if (height > 0 && firstScreenContainer != null) {
                firstScreenContainer.setMinimumHeight(height);
                ViewGroup.LayoutParams lp = firstScreenContainer.getLayoutParams();
                if (lp != null) {
                    lp.height = height;
                    firstScreenContainer.setLayoutParams(lp);
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerScanReceiver();
    }

    @Override
    protected void onPause() {
        unregisterScanReceiver();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("提示")
                .setMessage("退出程序？")
                .setNegativeButton("否", null)
                .setPositiveButton("是", (d, which) -> handleExitConfirmed())
                .show();
        styleDialogButtonsDefaultPositive(dialog);
    }

    private void handleExitConfirmed() {
        if (!hasUnsavedChanges()) {
            finish();
            return;
        }
        AlertDialog saveDialog = new AlertDialog.Builder(this)
                .setTitle("提示")
                .setMessage("保存当前患者数据？")
                .setNegativeButton("否", (d, which) -> finish())
                .setPositiveButton("是", (d, which) -> {
                    if (saveAndNext()) {
                        finish();
                    }
                })
                .show();
        styleDialogButtonsDefaultPositive(saveDialog);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();

        // Always let physical digits, numpad digits, and backspace pass straight through
        if (DpadAwareEditText.isDigitOrBackspace(keyCode)) {
            return super.dispatchKeyEvent(event);
        }

        // Track yellow scan button press time whenever it is dispatched
        if (isScanTriggerKey(keyCode)) {
            lastScanKeyDownMs = SystemClock.uptimeMillis();
            if (getCurrentFocus() == btnSaveNext) {
                return true;
            }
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
            focusButtonFromDpad(current, target);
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
        if (editingRecordId > 0 && hasUnsavedChanges()) {
            confirmSaveHistoryBefore(() -> performNavigateHistory(delta));
            return;
        }
        performNavigateHistory(delta);
    }

    private void performNavigateHistory(int delta) {
        historyList = dbHelper.getAllRecords();
        if (historyList.isEmpty()) {
            Toast.makeText(this, "暂无历史记录", Toast.LENGTH_SHORT).show();
            return;
        }

        if (historyIndex == -1) {
            if (delta < 0) {
                // Save current in-progress draft before jumping into history
                saveDraftFromForm();
                historyIndex = historyList.size() - 1;
            } else {
                // Already in new-record / draft mode
                return;
            }
        } else {
            int nextIndex = historyIndex + delta;
            if (nextIndex < 0) {
                Toast.makeText(this, "已是最早一条记录", Toast.LENGTH_SHORT).show();
                return;
            }
            if (nextIndex >= historyList.size()) {
                // Stepping past the newest record restores the user's draft (never wipes it!)
                historyIndex = -1;
                editingRecordId = -1;
                loadedHistorySnapshot = null;
                restoreDraftToForm();
                tvStatus.setText("等待录入");
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
                return;
            }
            historyIndex = nextIndex;
        }

        applyHistoryRecordToForm(historyList.get(historyIndex), historyIndex);
    }

    private void saveDraftFromForm() {
        draftRecord = readCurrentFormRecord("");
        hasDraft = true;
    }

    private void restoreDraftToForm() {
        if (hasDraft && draftRecord != null) {
            etSeqNo.setText(nonEmpty(draftRecord.seqNo, ""));
            etGender.setText(nonEmpty(draftRecord.gender, ""));
            etName.setText(nonEmpty(draftRecord.name, ""));
            etAge.setText(nonEmpty(draftRecord.age, ""));
            etSystolic.setText(nonEmpty(draftRecord.systolic, ""));
            etDiastolic.setText(nonEmpty(draftRecord.diastolic, ""));
            etHeartRate.setText(nonEmpty(draftRecord.heartRate, ""));
            lastRawBarcode = nonEmpty(draftRecord.rawBarcode, "");
            lastBarcodeType = nonEmpty(draftRecord.barcodeType, "");
            lastBarcodeTypeName = nonEmpty(draftRecord.barcodeTypeName, "");
        } else {
            clearFormFieldsOnly();
        }
    }

    private void clearDraft() {
        hasDraft = false;
        draftRecord = null;
    }

    private void applyHistoryRecordToForm(VitalRecord record, int indexInList) {
        editingRecordId = record.id;
        loadedHistorySnapshot = copyRecord(record);
        lastRawBarcode = nonEmpty(record.rawBarcode, "");
        lastBarcodeType = nonEmpty(record.barcodeType, "");
        lastBarcodeTypeName = nonEmpty(record.barcodeTypeName, "");

        etSeqNo.setText(nonEmpty(record.seqNo, ""));
        etGender.setText(nonEmpty(record.gender, ""));
        etName.setText(nonEmpty(record.name, ""));
        etAge.setText(nonEmpty(record.age, ""));
        etSystolic.setText(nonEmpty(record.systolic, ""));
        etDiastolic.setText(nonEmpty(record.diastolic, ""));
        etHeartRate.setText(nonEmpty(record.heartRate, ""));

        if (indexInList >= 0 && !historyList.isEmpty()) {
            tvStatus.setText("历史 " + (indexInList + 1) + "/" + historyList.size());
        } else {
            tvStatus.setText("已载入记录");
        }
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.colorPrimary));
        focusViewAtEnd(etSystolic);
    }

    private void initViews() {
        scrollView = findViewById(R.id.scrollView);
        firstScreenContainer = findViewById(R.id.firstScreenContainer);

        tvStatus = findViewById(R.id.tvStatus);
        tvRecordCount = findViewById(R.id.tvRecordCount);

        etSeqNo = findViewById(R.id.etSeqNo);
        etGender = findViewById(R.id.etGender);
        etName = findViewById(R.id.etName);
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
                etGender,
                etName,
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
        etGender.setOnDpadKeyListener(dpadListener);
        etName.setOnDpadKeyListener(dpadListener);
        etAge.setOnDpadKeyListener(dpadListener);
        etSystolic.setOnDpadKeyListener(dpadListener);
        etDiastolic.setOnDpadKeyListener(dpadListener);
        etHeartRate.setOnDpadKeyListener(dpadListener);
        etSearchKeyword.setOnDpadKeyListener(dpadListener);

        // Keep single-tap touch mode (focusableInTouchMode=false) whenever buttons are unfocused,
        // while allowing focusButtonFromDpad() to visibly highlight them via physical keys.
        View.OnFocusChangeListener resetTouchModeOnBlur = (v, hasFocus) -> {
            if (!hasFocus && v.isFocusableInTouchMode()) {
                v.setFocusableInTouchMode(false);
            }
        };
        btnSaveNext.setOnFocusChangeListener(resetTouchModeOnBlur);
        btnSearch.setOnFocusChangeListener(resetTouchModeOnBlur);
        btnExportCsv.setOnFocusChangeListener(resetTouchModeOnBlur);
        btnDeleteRecord.setOnFocusChangeListener(resetTouchModeOnBlur);
    }

    private void focusButtonFromDpad(View current, View button) {
        hideKeyboard(current);
        if (button.isInTouchMode()) {
            button.setFocusableInTouchMode(true);
        }
        button.requestFocus();
    }

    private void bindEvents() {
        // Real-time validation coloring for vitals (Heart rate normal range: 60~100)
        attachVitalWatcher(etSystolic, 90, 139, 40, 250);
        attachVitalWatcher(etDiastolic, 60, 89, 30, 180);
        attachVitalWatcher(etHeartRate, 60, 100, 30, 220);

        // Strict Enter flow: 收缩压 -> 舒张压 -> 心率 -> 保存按钮
        bindEnterJump(etSystolic, etDiastolic);
        bindEnterJump(etDiastolic, etHeartRate);
        bindEnterJump(etHeartRate, btnSaveNext);

        // Save ONLY on manual physical ENTER / NUMPAD_ENTER (swallow ACTION_UP too to avoid double-fire).
        // Completely isolate yellow scan button (DPAD_CENTER, F1-F12, CAMERA, vendor keys >=188) from Save.
        btnSaveNext.setOnKeyListener((v, keyCode, event) -> {
            if (isScanTriggerKey(keyCode)) {
                lastScanKeyDownMs = SystemClock.uptimeMillis();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    long now = SystemClock.uptimeMillis();
                    if (now - lastScanTimeMs >= 800L && now - lastScanKeyDownMs >= 1500L) {
                        saveAndNext();
                    }
                }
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

        btnSaveNext.setOnClickListener(v -> {
            long now = SystemClock.uptimeMillis();
            if (now - lastScanTimeMs < 800L || now - lastScanKeyDownMs < 1500L) {
                return;
            }
            saveAndNext();
        });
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
        long now = SystemClock.uptimeMillis();
        // Guard 1: ignore trailing Enter/CR suffix sent right after a scanner broadcast
        if (now - lastScanTimeMs < 200L) {
            return true;
        }
        // Guard 2: prevent onKeyListener + onEditorActionListener double-jumping 2 fields
        if (now - lastEnterJumpMs < 100L) {
            return true;
        }
        lastEnterJumpMs = now;
        if (to instanceof Button) {
            focusButtonFromDpad(from, to);
        } else {
            to.requestFocus();
        }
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
        // When viewing a modified history record, ask whether to save edits before starting a new scan.
        if (editingRecordId > 0 && hasUnsavedChanges()) {
            confirmSaveHistoryBefore(() -> applyScannedBarcode(barcode, typeVal, typeNameVal));
            return;
        }
        // Only prompt to clear when in new-entry mode with unsaved input;
        // when browsing an unmodified saved history record, start a new scan directly.
        if (editingRecordId <= 0 && hasAnyPatientData()) {
            String curSeq = getTrimmed(etSeqNo);
            String curName = getTrimmed(etName);
            String detail = "体检号：" + nonEmpty(curSeq, "-") + "  姓名：" + nonEmpty(curName, "-");
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("提示")
                    .setMessage("清空当前患者数据？\n" + detail)
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确定", (d, which) -> applyScannedBarcode(barcode, typeVal, typeNameVal))
                    .show();
            styleDialogButtonsDefaultPositive(dialog);
            return;
        }
        applyScannedBarcode(barcode, typeVal, typeNameVal);
    }

    private void applyScannedBarcode(String barcode, String typeVal, String typeNameVal) {
        lastScanTimeMs = SystemClock.uptimeMillis();
        // New scan always enters new-record mode
        historyIndex = -1;
        editingRecordId = -1;
        loadedHistorySnapshot = null;
        clearDraft();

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
            tvStatus.setText("已扫码录入");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
        } else {
            tvStatus.setText("不足4段，已填体检号");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusWarn));
        }

        scrollView.scrollTo(0, 0);
        // Delay focus lock so UI refresh completes and cursor stays firmly on systolic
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

    private boolean saveAndNext() {
        if (!validateRequiredField(etSeqNo, "请填写体检号")
                || !validateRequiredField(etGender, "请填写性别")
                || !validateRequiredField(etName, "请填写姓名")
                || !validateRequiredField(etAge, "请填写年龄")
                || !validateRequiredField(etSystolic, "请填写收缩压")
                || !validateRequiredField(etDiastolic, "请填写舒张压")
                || !validateRequiredField(etHeartRate, "请填写心率")) {
            return false;
        }

        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        VitalRecord record = readCurrentFormRecord(now);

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
            return false;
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
        loadedHistorySnapshot = null;
        clearDraft();
        historyList = dbHelper.getAllRecords();

        refreshRecordCount();
        clearFormFieldsOnly();
        hideKeyboard(getCurrentFocus());
        scrollView.scrollTo(0, 0);
        focusSystolic();

        if (csvOk) {
            tvStatus.setText("等待录入");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
            showBigToast(isUpdate ? "已更新记录" : "保存成功");
        } else {
            tvStatus.setText("库已存，CSV异常");
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusWarn));
            showBigToast("数据库已保存\nCSV写入失败");
        }
        return true;
    }

    private boolean validateRequiredField(EditText editText, String message) {
        if (getTrimmed(editText).isEmpty()) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            scrollView.scrollTo(0, 0);
            focusViewAtEnd(editText);
            return false;
        }
        return true;
    }

    private void showBigToast(String message) {
        showBigToast(message, Toast.LENGTH_SHORT);
    }

    private void showBigToast(String message, int duration) {
        View view = LayoutInflater.from(this).inflate(R.layout.toast_big, null);
        TextView tv = view.findViewById(R.id.tvBigToastText);
        tv.setText(message);

        Toast toast = new Toast(getApplicationContext());
        toast.setDuration(duration);
        toast.setGravity(Gravity.CENTER, 0, 0);
        toast.setView(view);
        toast.show();
    }

    private void performSearch() {
        String keyword = getTrimmed(etSearchKeyword);
        llSearchResults.removeAllViews();

        if (keyword.isEmpty()) {
            tvSearchEmpty.setVisibility(View.VISIBLE);
            tvSearchEmpty.setText("请输入体检号或姓名后点击搜索");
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
            tvPerson.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tvPerson.getPaint().setFakeBoldText(true);

            TextView tvVitals = new TextView(this);
            String vitalsLine = "血压 " + nonEmpty(r.systolic, "-") + "/" + nonEmpty(r.diastolic, "-")
                    + " mmHg   心率 " + nonEmpty(r.heartRate, "-") + " 次/分";
            tvVitals.setText(vitalsLine);
            tvVitals.setTextColor(ContextCompat.getColor(this, R.color.colorPrimary));
            tvVitals.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);

            TextView tvTime = new TextView(this);
            tvTime.setText("保存时间：" + nonEmpty(r.createdAt, "-"));
            tvTime.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
            tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);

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
        if (editingRecordId > 0 && editingRecordId != record.id && hasUnsavedChanges()) {
            confirmSaveHistoryBefore(() -> performLoadRecordIntoForm(record));
            return;
        }
        performLoadRecordIntoForm(record);
    }

    private void performLoadRecordIntoForm(VitalRecord record) {
        if (historyIndex == -1) {
            saveDraftFromForm();
        }
        historyList = dbHelper.getAllRecords();
        historyIndex = -1;
        for (int i = 0; i < historyList.size(); i++) {
            if (historyList.get(i).id == record.id) {
                historyIndex = i;
                break;
            }
        }
        scrollView.smoothScrollTo(0, 0);
        applyHistoryRecordToForm(record, historyIndex);
    }

    private void confirmSaveHistoryBefore(Runnable proceed) {
        String seqNo = getTrimmed(etSeqNo);
        String name = getTrimmed(etName);
        String detail = "体检号：" + nonEmpty(seqNo, "-") + "  姓名：" + nonEmpty(name, "-");

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("提示")
                .setMessage("当前历史记录已修改，是否保存？\n" + detail)
                .setNegativeButton("否", (d, which) -> proceed.run())
                .setPositiveButton("是", (d, which) -> {
                    if (saveCurrentHistoryRecordOnly()) {
                        proceed.run();
                    }
                })
                .show();
        styleDialogButtonsDefaultPositive(dialog);
    }

    private boolean saveCurrentHistoryRecordOnly() {
        if (!validateRequiredField(etSeqNo, "请填写体检号")
                || !validateRequiredField(etGender, "请填写性别")
                || !validateRequiredField(etName, "请填写姓名")
                || !validateRequiredField(etAge, "请填写年龄")
                || !validateRequiredField(etSystolic, "请填写收缩压")
                || !validateRequiredField(etDiastolic, "请填写舒张压")
                || !validateRequiredField(etHeartRate, "请填写心率")) {
            return false;
        }

        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        VitalRecord record = readCurrentFormRecord(now);
        record.id = editingRecordId;

        if (dbHelper.updateRecord(record) <= 0) {
            Toast.makeText(this, "写入本地数据库失败", Toast.LENGTH_SHORT).show();
            return false;
        }

        try {
            CsvExporter.exportAllFromDb(this, dbHelper);
        } catch (IOException ignored) {
            // DB already updated; next export will regenerate CSV
        }

        loadedHistorySnapshot = copyRecord(record);
        historyList = dbHelper.getAllRecords();
        refreshRecordCount();
        showBigToast("已更新记录");
        return true;
    }

    private void confirmDeleteCurrentRecord() {
        if (editingRecordId <= 0) {
            Toast.makeText(this, "当前没有可删除的已保存记录", Toast.LENGTH_SHORT).show();
            return;
        }

        String seqNo = getTrimmed(etSeqNo);
        String name = getTrimmed(etName);
        String targetInfo = "体检号：" + nonEmpty(seqNo, "-") + "  姓名：" + nonEmpty(name, "-");

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("确认删除")
                .setMessage("确定要删除当前这条记录吗？\n" + targetInfo)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, which) -> deleteCurrentRecord())
                .show();
        styleDialogButtonsDefaultPositive(dialog);
    }

    private void styleDialogButtonsDefaultPositive(AlertDialog dialog) {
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
            negativeBtn.setFocusableInTouchMode(false);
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
            positiveBtn.setFocusableInTouchMode(false);
            positiveBtn.post(() -> {
                positiveBtn.setFocusableInTouchMode(true);
                positiveBtn.requestFocus();
            });
            positiveBtn.setOnFocusChangeListener((v, hasFocus) -> {
                if (!hasFocus && v.isFocusableInTouchMode()) {
                    v.setFocusableInTouchMode(false);
                }
            });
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
        loadedHistorySnapshot = null;
        historyList = dbHelper.getAllRecords();

        refreshRecordCount();
        restoreDraftToForm();
        hideKeyboard(getCurrentFocus());
        scrollView.scrollTo(0, 0);
        focusSystolic();

        tvStatus.setText("等待录入");
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.statusOk));
        showBigToast("已删除");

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

        // On Android 8.1/9 (API 26-28), request WRITE_EXTERNAL_STORAGE if not yet granted
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQ_WRITE_STORAGE
            );
            return;
        }

        performExportCsv(count);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_WRITE_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                int count = dbHelper.getRecordCount();
                if (count > 0) {
                    performExportCsv(count);
                }
            } else {
                Toast.makeText(this, "未授予存储权限，无法保存到下载目录", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void performExportCsv(int count) {
        String savedPath;
        try {
            savedPath = CsvExporter.saveToPublicDownloads(this, dbHelper);
        } catch (IOException e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }

        showBigToast("导出成功（共 " + count + " 条）\n" + savedPath, Toast.LENGTH_LONG);
    }

    private VitalRecord readCurrentFormRecord(String timestamp) {
        return new VitalRecord(
                getTrimmed(etSeqNo),
                getTrimmed(etName),
                getTrimmed(etGender),
                getTrimmed(etAge),
                getTrimmed(etSystolic),
                getTrimmed(etDiastolic),
                getTrimmed(etHeartRate),
                lastRawBarcode,
                lastBarcodeType,
                lastBarcodeTypeName,
                timestamp
        );
    }

    private VitalRecord copyRecord(VitalRecord src) {
        VitalRecord c = new VitalRecord(
                nonEmpty(src.seqNo, ""),
                nonEmpty(src.name, ""),
                nonEmpty(src.gender, ""),
                nonEmpty(src.age, ""),
                nonEmpty(src.systolic, ""),
                nonEmpty(src.diastolic, ""),
                nonEmpty(src.heartRate, ""),
                nonEmpty(src.rawBarcode, ""),
                nonEmpty(src.barcodeType, ""),
                nonEmpty(src.barcodeTypeName, ""),
                nonEmpty(src.createdAt, "")
        );
        c.id = src.id;
        return c;
    }

    private boolean hasAnyPatientData() {
        return !getTrimmed(etSeqNo).isEmpty()
                || !getTrimmed(etGender).isEmpty()
                || !getTrimmed(etName).isEmpty()
                || !getTrimmed(etAge).isEmpty()
                || !getTrimmed(etSystolic).isEmpty()
                || !getTrimmed(etDiastolic).isEmpty()
                || !getTrimmed(etHeartRate).isEmpty();
    }

    private boolean hasUnsavedChanges() {
        if (editingRecordId <= 0) {
            return hasAnyPatientData();
        }
        if (loadedHistorySnapshot == null) {
            return false;
        }
        return !getTrimmed(etSeqNo).equals(nonEmpty(loadedHistorySnapshot.seqNo, ""))
                || !getTrimmed(etGender).equals(nonEmpty(loadedHistorySnapshot.gender, ""))
                || !getTrimmed(etName).equals(nonEmpty(loadedHistorySnapshot.name, ""))
                || !getTrimmed(etAge).equals(nonEmpty(loadedHistorySnapshot.age, ""))
                || !getTrimmed(etSystolic).equals(nonEmpty(loadedHistorySnapshot.systolic, ""))
                || !getTrimmed(etDiastolic).equals(nonEmpty(loadedHistorySnapshot.diastolic, ""))
                || !getTrimmed(etHeartRate).equals(nonEmpty(loadedHistorySnapshot.heartRate, ""));
    }

    private void clearFormFieldsOnly() {
        etSeqNo.setText("");
        etGender.setText("");
        etName.setText("");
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

    private boolean isScanTriggerKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_SPACE
                || keyCode == KeyEvent.KEYCODE_CAMERA
                || keyCode == KeyEvent.KEYCODE_FOCUS
                || (keyCode >= KeyEvent.KEYCODE_BUTTON_A && keyCode <= KeyEvent.KEYCODE_BUTTON_MODE)
                || (keyCode >= KeyEvent.KEYCODE_F1 && keyCode <= KeyEvent.KEYCODE_F12)
                || keyCode >= 188;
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
