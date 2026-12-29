package com.newland.vitals;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public class VitalsDbHelper extends SQLiteOpenHelper {

    public static final String DB_NAME = "newland_vitals.db";
    public static final int DB_VERSION = 1;

    public static final String TABLE_RECORDS = "vital_records";
    public static final String COL_ID = "_id";
    public static final String COL_SEQ_NO = "seq_no";
    public static final String COL_NAME = "name";
    public static final String COL_GENDER = "gender";
    public static final String COL_AGE = "age";
    public static final String COL_SYSTOLIC = "systolic";
    public static final String COL_DIASTOLIC = "diastolic";
    public static final String COL_HEART_RATE = "heart_rate";
    public static final String COL_RAW_BARCODE = "raw_barcode";
    public static final String COL_BARCODE_TYPE = "barcode_type";
    public static final String COL_BARCODE_TYPE_NAME = "barcode_type_name";
    public static final String COL_CREATED_AT = "created_at";

    private static final String SQL_CREATE_TABLE =
            "CREATE TABLE " + TABLE_RECORDS + " ("
                    + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                    + COL_SEQ_NO + " TEXT, "
                    + COL_NAME + " TEXT, "
                    + COL_GENDER + " TEXT, "
                    + COL_AGE + " TEXT, "
                    + COL_SYSTOLIC + " TEXT, "
                    + COL_DIASTOLIC + " TEXT, "
                    + COL_HEART_RATE + " TEXT, "
                    + COL_RAW_BARCODE + " TEXT, "
                    + COL_BARCODE_TYPE + " TEXT, "
                    + COL_BARCODE_TYPE_NAME + " TEXT, "
                    + COL_CREATED_AT + " TEXT"
                    + ")";

    public VitalsDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(SQL_CREATE_TABLE);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_RECORDS);
        onCreate(db);
    }

    public long insertRecord(VitalRecord record) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_SEQ_NO, nonNull(record.seqNo));
        values.put(COL_NAME, nonNull(record.name));
        values.put(COL_GENDER, nonNull(record.gender));
        values.put(COL_AGE, nonNull(record.age));
        values.put(COL_SYSTOLIC, nonNull(record.systolic));
        values.put(COL_DIASTOLIC, nonNull(record.diastolic));
        values.put(COL_HEART_RATE, nonNull(record.heartRate));
        values.put(COL_RAW_BARCODE, nonNull(record.rawBarcode));
        values.put(COL_BARCODE_TYPE, nonNull(record.barcodeType));
        values.put(COL_BARCODE_TYPE_NAME, nonNull(record.barcodeTypeName));
        values.put(COL_CREATED_AT, nonNull(record.createdAt));
        return db.insert(TABLE_RECORDS, null, values);
    }

    public int updateRecord(VitalRecord record) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_SEQ_NO, nonNull(record.seqNo));
        values.put(COL_NAME, nonNull(record.name));
        values.put(COL_GENDER, nonNull(record.gender));
        values.put(COL_AGE, nonNull(record.age));
        values.put(COL_SYSTOLIC, nonNull(record.systolic));
        values.put(COL_DIASTOLIC, nonNull(record.diastolic));
        values.put(COL_HEART_RATE, nonNull(record.heartRate));
        values.put(COL_RAW_BARCODE, nonNull(record.rawBarcode));
        values.put(COL_BARCODE_TYPE, nonNull(record.barcodeType));
        values.put(COL_BARCODE_TYPE_NAME, nonNull(record.barcodeTypeName));
        values.put(COL_CREATED_AT, nonNull(record.createdAt));
        return db.update(TABLE_RECORDS, values, COL_ID + " = ?",
                new String[]{String.valueOf(record.id)});
    }

    public int deleteRecord(long id) {
        SQLiteDatabase db = getWritableDatabase();
        return db.delete(TABLE_RECORDS, COL_ID + " = ?",
                new String[]{String.valueOf(id)});
    }

    public int getRecordCount() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_RECORDS, null);
        try {
            if (cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
            return 0;
        } finally {
            cursor.close();
        }
    }

    public List<VitalRecord> getAllRecords() {
        List<VitalRecord> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor cursor = db.query(
                TABLE_RECORDS,
                null,
                null,
                null,
                null,
                null,
                COL_ID + " ASC"
        );
        try {
            while (cursor.moveToNext()) {
                VitalRecord r = new VitalRecord();
                r.id = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID));
                r.seqNo = cursor.getString(cursor.getColumnIndexOrThrow(COL_SEQ_NO));
                r.name = cursor.getString(cursor.getColumnIndexOrThrow(COL_NAME));
                r.gender = cursor.getString(cursor.getColumnIndexOrThrow(COL_GENDER));
                r.age = cursor.getString(cursor.getColumnIndexOrThrow(COL_AGE));
                r.systolic = cursor.getString(cursor.getColumnIndexOrThrow(COL_SYSTOLIC));
                r.diastolic = cursor.getString(cursor.getColumnIndexOrThrow(COL_DIASTOLIC));
                r.heartRate = cursor.getString(cursor.getColumnIndexOrThrow(COL_HEART_RATE));
                r.rawBarcode = cursor.getString(cursor.getColumnIndexOrThrow(COL_RAW_BARCODE));
                r.barcodeType = cursor.getString(cursor.getColumnIndexOrThrow(COL_BARCODE_TYPE));
                r.barcodeTypeName = cursor.getString(cursor.getColumnIndexOrThrow(COL_BARCODE_TYPE_NAME));
                r.createdAt = cursor.getString(cursor.getColumnIndexOrThrow(COL_CREATED_AT));
                list.add(r);
            }
        } finally {
            cursor.close();
        }
        return list;
    }

    public List<VitalRecord> searchRecords(String keyword) {
        List<VitalRecord> list = new ArrayList<>();
        if (keyword == null || keyword.trim().isEmpty()) {
            return list;
        }
        String pattern = "%" + keyword.trim() + "%";
        SQLiteDatabase db = getReadableDatabase();
        Cursor cursor = db.query(
                TABLE_RECORDS,
                null,
                COL_SEQ_NO + " LIKE ? OR " + COL_NAME + " LIKE ?",
                new String[]{pattern, pattern},
                null,
                null,
                COL_ID + " DESC",
                "50"
        );
        try {
            while (cursor.moveToNext()) {
                VitalRecord r = new VitalRecord();
                r.id = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID));
                r.seqNo = cursor.getString(cursor.getColumnIndexOrThrow(COL_SEQ_NO));
                r.name = cursor.getString(cursor.getColumnIndexOrThrow(COL_NAME));
                r.gender = cursor.getString(cursor.getColumnIndexOrThrow(COL_GENDER));
                r.age = cursor.getString(cursor.getColumnIndexOrThrow(COL_AGE));
                r.systolic = cursor.getString(cursor.getColumnIndexOrThrow(COL_SYSTOLIC));
                r.diastolic = cursor.getString(cursor.getColumnIndexOrThrow(COL_DIASTOLIC));
                r.heartRate = cursor.getString(cursor.getColumnIndexOrThrow(COL_HEART_RATE));
                r.rawBarcode = cursor.getString(cursor.getColumnIndexOrThrow(COL_RAW_BARCODE));
                r.barcodeType = cursor.getString(cursor.getColumnIndexOrThrow(COL_BARCODE_TYPE));
                r.barcodeTypeName = cursor.getString(cursor.getColumnIndexOrThrow(COL_BARCODE_TYPE_NAME));
                r.createdAt = cursor.getString(cursor.getColumnIndexOrThrow(COL_CREATED_AT));
                list.add(r);
            }
        } finally {
            cursor.close();
        }
        return list;
    }

    private String nonNull(String s) {
        return s == null ? "" : s;
    }
}
