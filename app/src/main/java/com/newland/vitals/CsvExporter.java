package com.newland.vitals;

import android.content.Context;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class CsvExporter {

    public static final String CSV_FILE_NAME = "vital_records.csv";
    private static final String HEADER = "序号,姓名,性别,年龄,收缩压,舒张压,心率,记录时间,码制类型,码制名称,原始条码";

    private CsvExporter() {
    }

    public static File getCsvFile(Context context) {
        File baseDir = context.getExternalFilesDir(null);
        if (baseDir == null) {
            baseDir = context.getFilesDir();
        }
        File exportDir = new File(baseDir, "exports");
        if (!exportDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            exportDir.mkdirs();
        }
        return new File(exportDir, CSV_FILE_NAME);
    }

    public static File appendRecord(Context context, VitalRecord record) throws IOException {
        File file = getCsvFile(context);
        boolean isNewFile = !file.exists() || file.length() == 0;

        try (FileOutputStream fos = new FileOutputStream(file, true);
             BufferedWriter writer = new BufferedWriter(
                     new OutputStreamWriter(fos, StandardCharsets.UTF_8))) {
            if (isNewFile) {
                writer.write('\uFEFF'); // UTF-8 BOM for Excel compatibility
                writer.write(HEADER);
                writer.newLine();
            }
            writer.write(formatRow(record));
            writer.newLine();
            writer.flush();
        }
        return file;
    }

    public static File exportAllFromDb(Context context, VitalsDbHelper dbHelper) throws IOException {
        File file = getCsvFile(context);
        List<VitalRecord> records = dbHelper.getAllRecords();

        try (FileOutputStream fos = new FileOutputStream(file, false);
             BufferedWriter writer = new BufferedWriter(
                     new OutputStreamWriter(fos, StandardCharsets.UTF_8))) {
            writer.write('\uFEFF');
            writer.write(HEADER);
            writer.newLine();
            for (VitalRecord record : records) {
                writer.write(formatRow(record));
                writer.newLine();
            }
            writer.flush();
        }
        return file;
    }

    private static String formatRow(VitalRecord r) {
        return escapeCsv(r.seqNo) + ","
                + escapeCsv(r.name) + ","
                + escapeCsv(r.gender) + ","
                + escapeCsv(r.age) + ","
                + escapeCsv(r.systolic) + ","
                + escapeCsv(r.diastolic) + ","
                + escapeCsv(r.heartRate) + ","
                + escapeCsv(r.createdAt) + ","
                + escapeCsv(r.barcodeType) + ","
                + escapeCsv(r.barcodeTypeName) + ","
                + escapeCsv(r.rawBarcode);
    }

    private static String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        boolean needQuote = value.contains(",")
                || value.contains("\"")
                || value.contains("\n")
                || value.contains("\r");
        if (needQuote) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
