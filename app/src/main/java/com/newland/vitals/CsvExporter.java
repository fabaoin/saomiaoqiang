package com.newland.vitals;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class CsvExporter {

    public static final String CSV_FILE_NAME = "vital_records.csv";
    public static final String EXPORT_FOLDER_NAME = "体检血压录入";
    private static final String HEADER = "体检号,姓名,性别,年龄,收缩压,舒张压,心率,记录时间,码制类型,码制名称,原始条码";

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

        try (FileOutputStream fos = new FileOutputStream(file, false)) {
            writeCsvContent(fos, records);
        }
        return file;
    }

    /**
     * Save a timestamped CSV directly to Download/体检血压录入/ for easy USB/file-manager pickup.
     * Supports both Android 10+ (MediaStore) and Android 8.1/9 (public Downloads directory).
     * Returns a user-facing saved path string.
     */
    public static String saveToPublicDownloads(Context context, VitalsDbHelper dbHelper) throws IOException {
        List<VitalRecord> records = dbHelper.getAllRecords();
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
        String fileName = "体检血压录入_" + ts + ".csv";

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = context.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/" + EXPORT_FOLDER_NAME);

            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IOException("无法创建下载目录文件");
            }
            try (OutputStream os = resolver.openOutputStream(uri)) {
                if (os == null) {
                    throw new IOException("无法写入下载目录文件");
                }
                writeCsvContent(os, records);
            }
            return "Download/" + EXPORT_FOLDER_NAME + "/" + fileName;
        } else {
            File downloadsRoot = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS);
            File targetDir = new File(downloadsRoot, EXPORT_FOLDER_NAME);
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw new IOException("无法创建目录：" + targetDir.getAbsolutePath());
            }
            File targetFile = new File(targetDir, fileName);
            try (FileOutputStream fos = new FileOutputStream(targetFile, false)) {
                writeCsvContent(fos, records);
            }
            return targetFile.getAbsolutePath();
        }
    }

    private static void writeCsvContent(OutputStream os, List<VitalRecord> records) throws IOException {
        try (BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(os, StandardCharsets.UTF_8))) {
            writer.write('\uFEFF');
            writer.write(HEADER);
            writer.newLine();
            for (VitalRecord record : records) {
                writer.write(formatRow(record));
                writer.newLine();
            }
            writer.flush();
        }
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
