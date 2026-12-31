use regex::Regex;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct OcrLineIn {
    pub text: String,
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct ParsedRow {
    pub merchant: String,
    pub amount_paise: i64,
    pub direction: String, // "DEBIT" | "CREDIT"
    pub occurred_at_ms: i64,
    pub fingerprint: String,
    pub is_failed: bool,
    pub is_uncertain: bool,
    pub raw_line: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct OcrParseResult {
    pub rows: Vec<ParsedRow>,
    pub skipped_failed: usize,
    pub total_lines: usize,
    pub sample_lines: Vec<String>,
    pub raw_text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct SmsParseOut {
    pub status: String, // accepted | needs_review | rejected
    pub reason: String,
    pub amount_paise: Option<i64>,
    pub direction: Option<String>,
    pub account_hint: Option<String>,
    pub merchant: Option<String>,
    pub fingerprint: Option<String>,
}

fn sha256_hex(input: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(input.as_bytes());
    let out = hasher.finalize();
    let mut s = String::with_capacity(out.len() * 2);
    for b in out {
        s.push_str(&format!("{:02x}", b));
    }
    s
}

pub fn normalize_merchant(value: &str) -> String {
    let lower = value.to_lowercase();
    let mut cleaned = String::with_capacity(lower.len());
    for ch in lower.chars() {
        if ch.is_ascii_alphanumeric() || ch.is_whitespace() {
            cleaned.push(ch);
        } else {
            cleaned.push(' ');
        }
    }
    let collapsed = cleaned.split_whitespace().collect::<Vec<_>>().join(" ");
    let trimmed = collapsed.trim().to_string();
    let out = if trimmed.is_empty() { "upi transaction".to_string() } else { trimmed };
    out.chars().take(48).collect()
}

pub fn normalize_hint(value: &str) -> String {
    let t = value.trim().to_uppercase();
    if t.is_empty() { "UNKNOWN".to_string() } else { t }
}

pub fn fingerprint_ocr(amount_paise: i64, direction: &str, occurred_at_ms: i64, merchant: &str) -> String {
    let minute_bucket = occurred_at_ms / 60_000;
    let dir = if direction == "CREDIT" { "C" } else { "D" };
    let merchant_key = normalize_merchant(merchant);
    sha256_hex(&format!("OCR|{}|{}|{}|{}", amount_paise, dir, minute_bucket, merchant_key))
}

pub fn fingerprint_sms(amount_paise: i64, direction: &str, epoch_minute: i64, account_hint: &str) -> String {
    let dir = if direction == "CREDIT" { "C" } else { "D" };
    let hint = normalize_hint(account_hint);
    // amount formatted like 1234.56 in existing Kotlin? No, Kotlin used "%.2f" of double.
    // For deterministic paise arithmetic we encode paise and also keep a stable decimal string.
    let amount_str = format!("{}.{:02}", amount_paise / 100, (amount_paise % 100).abs());
    sha256_hex(&format!("{}|{}|{}|{}", amount_str, dir, epoch_minute, hint))
}

fn parse_amount_paise(text: &str) -> Option<(i64, std::ops::Range<usize>, String)> {
    // returns (paise, byte range, sign/suffix hint)
    let re = Regex::new(r"(?i)([+\-−])?\s*(?:(?:₹|rs\.?|inr)\s*)?([+\-−])?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)(?:\s*(cr|dr|credit|debit))?").ok()?;
    // Prefer currency-marked match by scanning all
    let mut best: Option<(i64, std::ops::Range<usize>, String, i64)> = None; // score
    for caps in re.captures_iter(text) {
        let m = caps.get(0)?;
        let raw = caps.get(3)?.as_str();
        let cleaned = raw.replace(',', "");
        let parts: Vec<&str> = cleaned.split('.').collect();
        let (rupees, paise) = match parts.as_slice() {
            [r] => (r.parse::<i64>().ok()?, 0i64),
            [r, p] => {
                let ru = r.parse::<i64>().ok()?;
                let pa = match p.len() {
                    0 => 0,
                    1 => p.parse::<i64>().ok()? * 10,
                    _ => p.chars().take(2).collect::<String>().parse::<i64>().ok()?,
                };
                (ru, pa)
            }
            _ => continue,
        };
        let mut value = rupees.saturating_mul(100).saturating_add(paise);
        if value <= 0 { continue; }
        let sign = caps.get(1).map(|x| x.as_str()).filter(|s| !s.is_empty())
            .or_else(|| caps.get(2).map(|x| x.as_str()).filter(|s| !s.is_empty()))
            .unwrap_or("");
        let suffix = caps.get(4).map(|x| x.as_str().to_lowercase()).unwrap_or_default();
        let has_currency = {
            let s = m.as_str().to_lowercase();
            s.contains('₹') || s.contains("rs") || s.contains("inr")
        };
        let has_decimal_or_comma = raw.contains('.') || raw.contains(',');
        let lower = text.to_lowercase();
        let has_ctx = has_currency || has_decimal_or_comma || lower.contains("debited") || lower.contains("credited") || lower.contains("paid") || lower.contains("received") || lower.contains("sent") || lower.contains("refund");
        if !has_ctx { continue; }
        let mut hint = String::new();
        if sign == "-" || sign == "−" { hint.push_str("NEG"); }
        if sign == "+" { hint.push_str("POS"); }
        if !suffix.is_empty() { hint.push_str(&suffix.to_uppercase()); }
        let score = (if has_currency { 1_000_000_000i64 } else { 0 }) + value;
        let replace = best.as_ref().map(|b| score > b.3).unwrap_or(true);
        if replace {
            // keep sign in value? no, direction handled separately
            let _ = sign;
            best = Some((value, m.range(), hint, score));
        }
    }
    best.map(|(v, r, h, _)| (v, r, h))
}

fn detect_direction(text: &str, amount_hint: &str) -> Option<String> {
    let lower = text.to_lowercase();
    if amount_hint.contains("NEG") || amount_hint.contains("DR") || amount_hint.contains("DEBIT") {
        return Some("DEBIT".to_string());
    }
    if amount_hint.contains("POS") || amount_hint == "CR" || amount_hint.contains("CREDIT") {
        // CR can be credit
        if amount_hint.contains("CR") && !amount_hint.contains("CREDIT") {
            return Some("CREDIT".to_string());
        }
        if amount_hint.contains("POS") || amount_hint.contains("CREDIT") { return Some("CREDIT".to_string()); }
    }
    let has_debit = ["paid to", "sent to", "debited", "debit", "paid", "sent", "withdrawn", "withdrawal", "transfer to", "spent", "purchase"].iter().any(|k| lower.contains(k)) || Regex::new(r"(?i)\bdr\b").unwrap().is_match(text);
    let has_credit = ["received from", "credited", "credit", "received", "refund", "cashback", "reward", "interest", "deposit"].iter().any(|k| lower.contains(k)) || Regex::new(r"(?i)\bcr\b").unwrap().is_match(text);
    if lower.contains("debited") && !lower.contains("credited") { return Some("DEBIT".to_string()); }
    if lower.contains("credited") && !lower.contains("debited") { return Some("CREDIT".to_string()); }
    if has_debit && !has_credit { return Some("DEBIT".to_string()); }
    if has_credit && !has_debit { return Some("CREDIT".to_string()); }
    None
}

fn is_failed(text: &str) -> bool {
    let lower = text.to_lowercase();
    ["failed", "pending", "reversed", "declined", "cancelled", "canceled", "did not go through", "unsuccessful", "processing"]
        .iter().any(|k| lower.contains(k))
}

fn parse_date_ms(text: &str, now_ms: i64) -> Option<i64> {
    // very small deterministic parser for supported formats; fallback handled by caller.
    let lower = text.to_lowercase();
    let now = chrono_like(now_ms);
    let (mut day, mut month, mut year) = (-1i32, -1i32, now.0);
    let dm = Regex::new(r"(?i)\b(\d{1,2})\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?,?(?:\s+(20\d{2}|\d{2}))?\b").ok()?;
    if let Some(c) = dm.captures(text) {
        day = c.get(1).and_then(|m| m.as_str().parse().ok()).unwrap_or(-1);
        month = month_num(c.get(2).map(|m| m.as_str()).unwrap_or(""));
        if let Some(y) = c.get(3) { year = norm_year(y.as_str().parse().unwrap_or(year)); }
    }
    if day < 0 {
        let md = Regex::new(r"(?i)\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?\s+(\d{1,2})(?:,?\s+(20\d{2}|\d{2}))?\b").ok()?;
        if let Some(c) = md.captures(text) {
            month = month_num(c.get(1).map(|m| m.as_str()).unwrap_or(""));
            day = c.get(2).and_then(|m| m.as_str().parse().ok()).unwrap_or(-1);
            if let Some(y) = c.get(3) { year = norm_year(y.as_str().parse().unwrap_or(year)); }
        }
    }
    if day < 0 {
        let sm = Regex::new(r"\b(\d{1,2})[/-](\d{1,2})[/-](\d{2,4})\b").ok()?;
        if let Some(c) = sm.captures(text) {
            day = c.get(1).and_then(|m| m.as_str().parse().ok()).unwrap_or(-1);
            month = c.get(2).and_then(|m| m.as_str().parse::<i32>().ok()).unwrap_or(0) - 1;
            if let Some(y) = c.get(3) { year = norm_year(y.as_str().parse().unwrap_or(year)); }
        }
    }
    if day < 0 {
        if lower.contains("today") { day = now.2; month = now.1; year = now.0; }
        else if lower.contains("yesterday") {
            let yest = days_from_civil(now.0, now.1, now.2) - 1;
            let (yy, mm, dd) = civil_from_days(yest);
            year = yy; month = mm; day = dd;
        }
    }
    if day < 1 || day > 31 || month < 0 || month > 11 { return None; }
    let (mut hour, mut minute, mut second) = (12i32, 0i32, 0i32);
    let tm = Regex::new(r"(?i)\b(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\s*([ap]m))?\b").ok()?;
    if let Some(c) = tm.captures(text) {
        hour = c.get(1).and_then(|m| m.as_str().parse().ok()).unwrap_or(12);
        minute = c.get(2).and_then(|m| m.as_str().parse().ok()).unwrap_or(0);
        second = c.get(3).and_then(|m| m.as_str().parse().ok()).unwrap_or(0);
        let ap = c.get(4).map(|m| m.as_str().to_lowercase()).unwrap_or_default();
        if ap == "pm" && hour < 12 { hour += 12; }
        if ap == "am" && hour == 12 { hour = 0; }
    }
    Some(civil_to_epoch_ms(year, month, day, hour, minute, second))
}

fn month_num(m: &str) -> i32 {
    match m.to_lowercase().as_str() {
        "jan" => 0, "feb" => 1, "mar" => 2, "apr" => 3, "may" => 4, "jun" => 5,
        "jul" => 6, "aug" => 7, "sep" => 8, "oct" => 9, "nov" => 10, "dec" => 11,
        _ => -1,
    }
}
fn norm_year(y: i32) -> i32 { if y < 100 { 2000 + y } else { y } }

// Minimal civil date math (UTC) to avoid external time crate.
fn days_from_civil(y: i32, m: i32, d: i32) -> i64 {
    let y = y as i64 - if m <= 1 { 1 } else { 0 };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400;
    let mp = m as i64 + if m > 1 { -3 } else { 9 };
    let doy = (153 * mp + 2) / 5 + d as i64 - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146097 + doe - 719468
}
fn civil_from_days(z: i64) -> (i32, i32, i32) {
    let z = z + 719468;
    let era = if z >= 0 { z } else { z - 146096 } / 146097;
    let doe = z - era * 146097;
    let yoe = (doe - doe/1460 + doe/36524 - doe/146096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365*yoe + yoe/4 - yoe/100);
    let mp = (5*doy + 2)/153;
    let d = doy - (153*mp+2)/5 + 1;
    let m = mp + if mp < 10 { 3 } else { -9 };
    let year = y + if m <= 2 { 1 } else { 0 };
    (year as i32, (m-1) as i32, d as i32)
}
fn civil_to_epoch_ms(y:i32,m:i32,d:i32,hh:i32,mm:i32,ss:i32) -> i64 {
    days_from_civil(y,m,d) * 86_400_000 + ((hh as i64)*3600 + (mm as i64)*60 + ss as i64) * 1000
}
fn chrono_like(now_ms: i64) -> (i32,i32,i32) {
    civil_from_days(now_ms / 86_400_000)
}

fn clean_merchant(raw: &str) -> String {
    let mut s = raw.to_string();
    let patterns = [
        r"(?i)([+\-−])?\s*(?:₹|Rs\.?|INR)\s*([+\-−])?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)",
        r"(?i)\b(\d{1,2})\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?,?(?:\s+(20\d{2}|\d{2}))?\b",
        r"(?i)\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?\s+(\d{1,2})(?:,?\s+(20\d{2}|\d{2}))?\b",
        r"\b(\d{1,2})[/-](\d{1,2})[/-](\d{2,4})\b",
        r"(?i)\b(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\s*([ap]m))?\b",
        r"(?i)\btoday\b",
        r"(?i)\byesterday\b",
        r"(?i)\b(?:rs\.?|inr|₹|cr|dr)\b",
    ];
    for p in patterns { s = Regex::new(p).unwrap().replace_all(&s, " ").to_string(); }
    for word in ["paid to","sent to","received from","payment to","money sent","money received","upi","transaction","successful","completed","success","debit","credited","debited","credit","payment successful","sent via upi","received via upi","to:","from:","via"] {
        s = Regex::new(&format!(r"(?i)\b{}\b", regex::escape(word))).unwrap().replace_all(&s, " ").to_string();
    }
    s = Regex::new(r"[|•·→@#]").unwrap().replace_all(&s, " ").to_string();
    s = s.split_whitespace().collect::<Vec<_>>().join(" ");
    s.trim_matches(|c: char| [' ', '-', '−', ',', '.', ':', ';'].contains(&c)).chars().take(60).collect::<String>().trim().to_string()
}

pub fn parse_ocr_lines(lines_in: &[OcrLineIn], now_ms: i64) -> OcrParseResult {
    let mut lines: Vec<OcrLineIn> = lines_in.iter().filter(|l| !l.text.trim().is_empty()).cloned().collect();
    lines.sort_by(|a,b| {
        let ca = (a.top + a.bottom) / 2;
        let cb = (b.top + b.bottom) / 2;
        ca.cmp(&cb).then(a.left.cmp(&b.left))
    });
    let raw_text = lines.iter().map(|l| l.text.trim().to_string()).collect::<Vec<_>>().join("\n");
    let sample_lines = lines.iter().take(12).map(|l| l.text.trim().to_string()).collect::<Vec<_>>();
    let mut bands: Vec<Vec<OcrLineIn>> = Vec::new();
    let mut band_bottom: i32 = 0;
    for line in &lines {
        let center = (line.top + line.bottom) / 2;
        let height = (line.bottom - line.top).max(8);
        let threshold = (height as f32 * 0.55) as i32;
        if bands.is_empty() || center > band_bottom + threshold {
            bands.push(vec![line.clone()]);
            band_bottom = line.bottom;
        } else {
            if let Some(last) = bands.last_mut() { last.push(line.clone()); }
            if line.bottom > band_bottom { band_bottom = line.bottom; }
        }
    }
    for band in &mut bands { band.sort_by_key(|l| l.left); }

    let mut rows: Vec<ParsedRow> = Vec::new();
    let mut skipped_failed = 0usize;
    let mut current_date: Option<i64> = None;
    let mut pending_merchant: Option<String> = None;

    for i in 0..bands.len() {
        let band_text = bands[i].iter().map(|l| l.text.trim()).collect::<Vec<_>>().join(" ");
        let text = Regex::new(r"\s+").unwrap().replace_all(band_text.trim(), " ").to_string();
        if text.is_empty() { continue; }
        let lower = text.to_lowercase();
        let date_here = parse_date_ms(&text, now_ms);
        if let Some(d) = date_here { current_date = Some(d); }
        let failed = is_failed(&text);
        let amount = parse_amount_paise(&text);
        let has_debit = ["paid to","sent to","debited","debit","paid","sent","withdrawn","withdrawal","transfer to","spent","purchase"].iter().any(|k| lower.contains(k)) || Regex::new(r"(?i)\bdr\b").unwrap().is_match(&text);
        let has_credit = ["received from","credited","credit","received","refund","cashback","reward","interest","deposit"].iter().any(|k| lower.contains(k)) || Regex::new(r"(?i)\bcr\b").unwrap().is_match(&text);

        if failed {
            if amount.is_some() || has_debit || has_credit { skipped_failed += 1; }
            continue;
        }

        if let Some((amount_paise, range, hint)) = amount {
            let mut direction = detect_direction(&text, &hint).unwrap_or_else(|| "DEBIT".to_string());
            if direction.is_empty() { direction = "DEBIT".to_string(); }
            let occurred = date_here.or(current_date).unwrap_or_else(|| {
                // noon today fallback in UTC-ish
                let (y,m,d) = chrono_like(now_ms);
                civil_to_epoch_ms(y,m,d,12,0,0)
            });
            let occurred = parse_date_ms(&text, occurred).unwrap_or(occurred);
            let mut merchant = clean_merchant(&text);
            if merchant.is_empty() || merchant.to_lowercase() == "upi" || merchant.to_lowercase() == "transaction" {
                if let Some(pm) = pending_merchant.clone() {
                    if !pm.is_empty() { merchant = pm; }
                }
            }
            // if merchant still generic, try previous band text
            if (merchant.is_empty() || merchant == "upi transaction") && i > 0 {
                let prev = bands[i-1].iter().map(|l| l.text.trim()).collect::<Vec<_>>().join(" ");
                let prev_clean = clean_merchant(&prev);
                if !prev_clean.is_empty() { merchant = prev_clean; }
            }
            if merchant.is_empty() { merchant = "UPI transaction".to_string(); }
            let fp = fingerprint_ocr(amount_paise, &direction, occurred, &merchant);
            rows.push(ParsedRow {
                merchant,
                amount_paise,
                direction,
                occurred_at_ms: occurred,
                fingerprint: fp,
                is_failed: false,
                is_uncertain: false,
                raw_line: text.clone(),
            });
            pending_merchant = None;
            continue;
        }

        // no amount: maybe merchant line
        let cleaned = clean_merchant(&text);
        let is_noise = cleaned.is_empty() || Regex::new(r"(?i)^(today|yesterday|history|transaction history|recent transactions|all transactions|upi transactions|your transactions|payments?|banking|balance|check balance)$").unwrap().is_match(cleaned.trim());
        if !is_noise {
            let next_has_amount = if i + 1 < bands.len() {
                let next_text = bands[i+1].iter().map(|l| l.text.trim()).collect::<Vec<_>>().join(" ");
                parse_amount_paise(&next_text).is_some()
            } else { false };
            if next_has_amount {
                pending_merchant = Some(match pending_merchant {
                    Some(p) if !p.is_empty() => p,
                    _ => cleaned,
                });
            } else {
                pending_merchant = Some(cleaned);
            }
        }
        let _ = range; // reserved
    }

    // Deduplicate exact overlaps
    let mut seen = std::collections::HashSet::new();
    let mut deduped = Vec::new();
    for r in rows {
        if seen.insert(r.fingerprint.clone()) { deduped.push(r); }
    }

    OcrParseResult {
        rows: deduped,
        skipped_failed,
        total_lines: lines.len(),
        sample_lines,
        raw_text,
    }
}

pub fn parse_sms(sender: &str, body: &str, received_at_ms: i64, allowed_senders: &[String]) -> SmsParseOut {
    let sender_clean = sender.trim();
    let body_clean = body.trim();
    if sender_clean.is_empty() || body_clean.is_empty() {
        return SmsParseOut { status: "rejected".into(), reason: "empty".into(), amount_paise: None, direction: None, account_hint: None, merchant: None, fingerprint: None };
    }
    let lower = body_clean.to_lowercase();
    let fraud_patterns = ["http://","https://","bit.ly","tinyurl.com","t.co","rb.gy","is.gd","claim now","click here","lottery","winner","won","urgent","otp","one time password","verification code"];
    if fraud_patterns.iter().any(|p| lower.contains(p)) {
        return SmsParseOut { status: "rejected".into(), reason: "fraud_pattern".into(), amount_paise: None, direction: None, account_hint: None, merchant: Some(sender_clean.into()), fingerprint: None };
    }
    if Regex::new(r"^\d{10}$").unwrap().is_match(sender_clean) { return SmsParseOut { status: "rejected".into(), reason: "personal_number".into(), amount_paise: None, direction: None, account_hint: None, merchant: Some(sender_clean.into()), fingerprint: None }; }
    let sender_upper = sender_clean.to_uppercase();
    if Regex::new(r"(?i)^[A-Z]{2}-(?:PROMO|OFFER|FREE|WIN|SALE|DEAL|ADV)\b").unwrap().is_match(&sender_upper) {
        return SmsParseOut { status: "rejected".into(), reason: "promo_sender".into(), amount_paise: None, direction: None, account_hint: None, merchant: Some(sender_clean.into()), fingerprint: None };
    }
    let amount = parse_amount_paise(body_clean).map(|(v,_,_)| v);
    let dir = detect_direction(body_clean, "");
    let has_txn_keyword = ["debited","debit","paid","sent","withdrawn","withdrew","spent","transferred to","credited","credit","received","deposited","refund"].iter().any(|k| lower.contains(k));
    if !has_txn_keyword && amount.is_none() { return SmsParseOut { status: "rejected".into(), reason: "not_transaction".into(), amount_paise: None, direction: None, account_hint: None, merchant: Some(sender_clean.into()), fingerprint: None }; }

    let official = ["AD-HDFCBK","VK-SBIUPI","VM-ICICIB","JK-ICICI","RA-KOTAK","UTI-SBI","HDFC-SMB","IDFC-FIRST","PNB-MUM","AXIS-IND","AD-SBIINB","VK-SBINB","AD-KOTAKB","AD-AXISBK","AD-ICICIB","AD-YESBNK","AD-PAYTM","AD-AUBANK"];
    let is_official = official.contains(&sender_upper.as_str());
    let is_whitelisted = allowed_senders.iter().any(|s| s.trim().eq_ignore_ascii_case(sender_clean));
    let is_bank_like = Regex::new(r"^[A-Z]{2}-[A-Z0-9]{3,}$").unwrap().is_match(&sender_upper);
    if !is_official && !is_whitelisted {
        let reason = if is_bank_like { "unverified_bank_sender" } else { "unknown_sender" };
        return SmsParseOut { status: "needs_review".into(), reason: reason.into(), amount_paise: amount, direction: dir, account_hint: account_hint(body_clean), merchant: Some(sender_clean.into()), fingerprint: None };
    }
    if !has_txn_keyword { return SmsParseOut { status: "needs_review".into(), reason: "missing_keyword".into(), amount_paise: amount, direction: dir, account_hint: account_hint(body_clean), merchant: Some(sender_clean.into()), fingerprint: None }; }
    let amount = match amount { Some(v) if v > 0 => v, _ => return SmsParseOut { status: "needs_review".into(), reason: "missing_amount".into(), amount_paise: amount, direction: dir, account_hint: account_hint(body_clean), merchant: Some(sender_clean.into()), fingerprint: None } };
    let dir = match dir { Some(d) => d, None => return SmsParseOut { status: "needs_review".into(), reason: "ambiguous_direction".into(), amount_paise: Some(amount), direction: None, account_hint: account_hint(body_clean), merchant: Some(sender_clean.into()), fingerprint: None } };
    let hint = match account_hint(body_clean) { Some(h) => h, None => return SmsParseOut { status: "needs_review".into(), reason: "missing_account_mask".into(), amount_paise: Some(amount), direction: Some(dir), account_hint: None, merchant: Some(sender_clean.into()), fingerprint: None } };
    let fp = fingerprint_sms(amount, &dir, received_at_ms / 60_000, &hint);
    SmsParseOut { status: "accepted".into(), reason: "ok".into(), amount_paise: Some(amount), direction: Some(dir), account_hint: Some(hint), merchant: Some(sender_clean.into()), fingerprint: Some(fp) }
}

fn account_hint(body: &str) -> Option<String> {
    if let Some(c) = Regex::new(r"\bXX\d{4}\b").unwrap().captures(body) { return c.get(0).map(|m| m.as_str().to_string()); }
    if let Some(c) = Regex::new(r"\b([A-Z])\s*/\s*([A-Z])\s*(\d{4})\b").unwrap().captures(body) {
        return Some(format!("{}/{}{}", c.get(1).unwrap().as_str(), c.get(2).unwrap().as_str(), c.get(3).unwrap().as_str()));
    }
    None
}

pub fn parse_ocr_json(input_json: &str, now_ms: i64) -> String {
    let lines: Vec<OcrLineIn> = serde_json::from_str(input_json).unwrap_or_default();
    let result = parse_ocr_lines(&lines, now_ms);
    serde_json::to_string(&result).unwrap_or_else(|_| "{\"rows\":[],\"skipped_failed\":0,\"total_lines\":0,\"sample_lines\":[],\"raw_text\":\"\"}".to_string())
}

pub fn parse_sms_json(sender: &str, body: &str, received_at_ms: i64, allowed_senders_json: &str) -> String {
    let allowed: Vec<String> = serde_json::from_str(allowed_senders_json).unwrap_or_default();
    let result = parse_sms(sender, body, received_at_ms, &allowed);
    serde_json::to_string(&result).unwrap_or_else(|_| "{\"status\":\"rejected\",\"reason\":\"serialization_error\"}".to_string())
}


// JNI export for Android (uses jni crate when building for Android target).
#[cfg(target_os = "android")]
mod android_jni {
    use super::*;
    use jni::objects::{JClass, JString};
    use jni::sys::{jlong, jstring};
    use jni::JNIEnv;

    fn jstr(env: &mut JNIEnv, s: JString) -> String {
        env.get_string(&s).map(|v| v.into()).unwrap_or_default()
    }
    fn out(env: &mut JNIEnv, s: String) -> jstring {
        env.new_string(s).unwrap_or_else(|_| env.new_string("{}").unwrap()).into_raw()
    }

    #[no_mangle]
    pub extern "system" fn Java_com_trackit_nativebridge_TrackItNative_parseOcrJson(
        mut env: JNIEnv,
        _class: JClass,
        lines_json: JString,
        now_ms: jlong,
    ) -> jstring {
        let input = jstr(&mut env, lines_json);
        let result = std::panic::catch_unwind(|| parse_ocr_json(&input, now_ms as i64))
            .unwrap_or_else(|_| "{\"rows\":[],\"skipped_failed\":0,\"total_lines\":0,\"sample_lines\":[],\"raw_text\":\"\"}".to_string());
        out(&mut env, result)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_trackit_nativebridge_TrackItNative_parseSmsJson(
        mut env: JNIEnv,
        _class: JClass,
        sender: JString,
        body: JString,
        received_at_ms: jlong,
        allowed_senders_json: JString,
    ) -> jstring {
        let sender = jstr(&mut env, sender);
        let body = jstr(&mut env, body);
        let allowed = jstr(&mut env, allowed_senders_json);
        let result = std::panic::catch_unwind(|| parse_sms_json(&sender, &body, received_at_ms as i64, &allowed))
            .unwrap_or_else(|_| "{\"status\":\"rejected\",\"reason\":\"native_error\"}".to_string());
        out(&mut env, result)
    }
}
