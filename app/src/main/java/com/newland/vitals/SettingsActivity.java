package com.newland.vitals;

import android.os.Bundle;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

public class SettingsActivity extends AppCompatActivity {

    private EditText etAction;
    private EditText etExtraBarcode1;
    private EditText etExtraBarcode2;
    private EditText etExtraType;
    private EditText etExtraTypeName;

    private ScanConfig scanConfig;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        scanConfig = new ScanConfig(this);

        etAction = findViewById(R.id.etAction);
        etExtraBarcode1 = findViewById(R.id.etExtraBarcode1);
        etExtraBarcode2 = findViewById(R.id.etExtraBarcode2);
        etExtraType = findViewById(R.id.etExtraType);
        etExtraTypeName = findViewById(R.id.etExtraTypeName);

        loadConfigToViews();

        Button btnSave = findViewById(R.id.btnSaveConfig);
        Button btnReset = findViewById(R.id.btnResetConfig);

        btnSave.setOnClickListener(v -> {
            scanConfig.save(
                    etAction.getText().toString(),
                    etExtraBarcode1.getText().toString(),
                    etExtraBarcode2.getText().toString(),
                    etExtraType.getText().toString(),
                    etExtraTypeName.getText().toString()
            );
            Toast.makeText(this, "广播设置已保存", Toast.LENGTH_SHORT).show();
            finish();
        });

        btnReset.setOnClickListener(v -> {
            scanConfig.resetDefaults();
            loadConfigToViews();
            Toast.makeText(this, "已恢复 Newland 默认参数", Toast.LENGTH_SHORT).show();
        });
    }

    private void loadConfigToViews() {
        etAction.setText(scanConfig.getAction());
        etExtraBarcode1.setText(scanConfig.getExtraBarcode1());
        etExtraBarcode2.setText(scanConfig.getExtraBarcode2());
        etExtraType.setText(scanConfig.getExtraType());
        etExtraTypeName.setText(scanConfig.getExtraTypeName());
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
