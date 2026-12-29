package com.newland.vitals;

public class VitalRecord {
    public long id;
    public String seqNo;
    public String name;
    public String gender;
    public String age;
    public String systolic;
    public String diastolic;
    public String heartRate;
    public String rawBarcode;
    public String barcodeType;
    public String barcodeTypeName;
    public String createdAt;

    public VitalRecord() {
    }

    public VitalRecord(String seqNo, String name, String gender, String age,
                       String systolic, String diastolic, String heartRate,
                       String rawBarcode, String barcodeType, String barcodeTypeName,
                       String createdAt) {
        this.seqNo = seqNo;
        this.name = name;
        this.gender = gender;
        this.age = age;
        this.systolic = systolic;
        this.diastolic = diastolic;
        this.heartRate = heartRate;
        this.rawBarcode = rawBarcode;
        this.barcodeType = barcodeType;
        this.barcodeTypeName = barcodeTypeName;
        this.createdAt = createdAt;
    }
}
