use trackit_core::{parse_ocr_lines, parse_sms, OcrLineIn, fingerprint_ocr};

fn l(text: &str, left: i32, top: i32, right: i32, bottom: i32) -> OcrLineIn {
    OcrLineIn { text: text.to_string(), left, top, right, bottom }
}

#[test]
fn parses_10_to_12_row_history_with_mixed_debit_credit_and_failed_rows() {
    let lines = vec![
        l("Today", 20, 20, 120, 60),
        l("Paid to Rahul Sharma", 20, 90, 260, 130),
        l("₹250.00", 520, 90, 640, 130),
        l("3:15 PM • UPI", 20, 135, 180, 165),

        l("Received from Ankit", 20, 190, 260, 230),
        l("+ Rs 1,200.00", 500, 190, 660, 230),
        l("2:40 PM", 20, 235, 120, 265),

        l("Sent to Swiggy", 20, 290, 220, 330),
        l("INR 389.50 debited", 500, 290, 700, 330),
        l("1:10 PM", 20, 335, 120, 365),

        l("Payment to Metro", 20, 390, 230, 430),
        l("₹60", 560, 390, 630, 430),
        l("12:05 PM", 20, 435, 130, 465),

        l("Paid to Amazon Pay", 20, 490, 260, 530),
        l("Rs. 2,499.00", 500, 490, 660, 530),
        l("11:01 AM", 20, 535, 130, 565),

        l("Failed", 20, 590, 100, 630),
        l("Paid to Uber", 20, 635, 200, 675),
        l("₹180.00", 560, 635, 650, 675),
        l("10:22 AM", 20, 680, 130, 710),

        l("Received from Employer", 20, 730, 300, 770),
        l("₹12,500.00 credited", 470, 730, 700, 770),
        l("Yesterday, 9:00 AM", 20, 775, 240, 805),

        l("Paid to Zomato", 20, 830, 220, 870),
        l("₹540.00", 560, 830, 660, 870),
        l("Yesterday 8:10 PM", 20, 875, 220, 905),

        l("Refund from IRCTC", 20, 930, 260, 970),
        l("INR 755.00 CR", 520, 930, 700, 970),
        l("Yesterday 7:00 PM", 20, 975, 220, 1005),

        l("Paid to Milk Shop", 20, 1030, 260, 1070),
        l("₹66.00", 560, 1030, 640, 1070),
        l("12 Dec, 7:30 AM", 20, 1075, 200, 1105),

        l("Sent to Ramesh", 20, 1130, 220, 1170),
        l("-₹1,000.00", 540, 1130, 660, 1170),
        l("12 Dec 6:00 PM", 20, 1175, 210, 1205),

        l("Received from Mom", 20, 1230, 250, 1270),
        l("₹2,000", 560, 1230, 650, 1270),
        l("11/12/2025 8:45 AM", 20, 1275, 240, 1305),
    ];

    let now_ms = 1_767_225_600_000i64;
    let result = parse_ocr_lines(&lines, now_ms);

    assert_eq!(result.rows.len(), 12, "expected 12 parsed rows, got {}: {:?}", result.rows.len(), result.rows);
    assert!(result.skipped_failed >= 1);

    assert_eq!(result.rows[0].amount_paise, 25000);
    assert_eq!(result.rows[0].direction, "DEBIT");
    assert_eq!(result.rows[1].amount_paise, 120000);
    assert_eq!(result.rows[1].direction, "CREDIT");
    assert_eq!(result.rows[2].amount_paise, 38950);
    assert_eq!(result.rows[2].direction, "DEBIT");
    assert_eq!(result.rows[6].amount_paise, 1_250_000);
    assert_eq!(result.rows[6].direction, "CREDIT");
    assert_eq!(result.rows[8].amount_paise, 75500);
    assert_eq!(result.rows[8].direction, "CREDIT");
    assert_eq!(result.rows[10].amount_paise, 100000);
    assert_eq!(result.rows[10].direction, "DEBIT");
    assert!(result.rows.iter().all(|r| r.amount_paise != 18000));
    assert!(result.rows.iter().any(|r| r.merchant.to_lowercase().contains("rahul")));
}

#[test]
fn single_receipt_regression() {
    let lines = vec![
        l("Paid to Cafe Coffee Day", 30, 100, 360, 150),
        l("INR 245.00", 420, 100, 560, 150),
        l("12 Dec 2025, 4:20 PM", 30, 160, 280, 200),
        l("UPI transaction successful", 30, 210, 300, 250),
    ];
    let result = parse_ocr_lines(&lines, 1_767_225_600_000);
    assert_eq!(result.rows.len(), 1);
    let row = &result.rows[0];
    assert_eq!(row.amount_paise, 24500);
    assert_eq!(row.direction, "DEBIT");
    assert!(row.merchant.to_lowercase().contains("cafe"));
}

#[test]
fn overlapping_screenshots_dedupe_by_fingerprint() {
    let row_a = fingerprint_ocr(25000, "DEBIT", 1_735_689_300_000, "Rahul Sharma");
    let row_b = fingerprint_ocr(25000, "DEBIT", 1_735_689_330_000, "Rahul  Sharma ");
    assert_eq!(row_a, row_b);
    let different = fingerprint_ocr(25100, "DEBIT", 1_735_689_300_000, "Rahul Sharma");
    assert_ne!(row_a, different);
}

#[test]
fn sms_parser_uses_paise_and_deterministic_fingerprint() {
    let out = parse_sms(
        "AD-HDFCBK",
        "Rs.1,250.50 debited from A/C XX1234 on 12-12-25 to VPA someone@bank UPI Ref 123456",
        1_735_689_300_000,
        &vec![],
    );
    assert_eq!(out.status, "accepted");
    assert_eq!(out.amount_paise, Some(125050));
    assert_eq!(out.direction.as_deref(), Some("DEBIT"));
    assert_eq!(out.account_hint.as_deref(), Some("XX1234"));
    assert!(out.fingerprint.is_some());
}
