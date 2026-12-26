<div align="center">

<img src="logo.png" alt="TrackIt Logo" width="130" />

# TrackIt

**Zero-effort expense tracking for the UPI era.**  
*No manual typing. No raw SMS uploads. Just automatic, offline-first clarity.*

<p>
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android" />
  <img src="https://img.shields.io/badge/Kotlin-2.0+-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Cloud-Firebase%20Spark-FFCA28?style=for-the-badge&logo=firebase&logoColor=black" alt="Firebase Spark" />
  <img src="https://img.shields.io/badge/Local%20DB-Room-003B57?style=for-the-badge&logo=sqlite&logoColor=white" alt="Room Database" />
</p>

<p>
  <a href="#-the-problem">Why TrackIt?</a> •
  <a href="#-core-features">Features</a> •
  <a href="#-how-it-works">How It Works</a> •
  <a href="#-screenshots">Screenshots</a> •
  <a href="#-tech-stack">Tech Stack</a> •
  <a href="#-getting-started">Getting Started</a>
</p>

---

</div>

## 💡 The Problem

Most expense trackers get uninstalled within a week for one simple reason: **manual entry is exhausting.**  
When you live on UPI, cards, and net banking, nobody wants to buy chai for ₹15 and then open a separate app just to log it.

**TrackIt flips the workflow.** Open it after a day—or a whole week—and your ledger is already waiting for you.

---

## ✨ Core Features

| Feature | What It Does |
| :--- | :--- |
| **📩 Auto Bank SMS Parsing** | Reads official bank debit/credit SMS alerts locally on your device and logs transactions automatically in the background. |
| **🛡️ Scam & Spam Filtering** | Rejects random 10-digit senders, phishing links, OTPs, and fake *"₹10,00,000 credited"* texts. Borderline messages go to a **Needs Review** quarantine tab. |
| **📸 Batch Screenshot Import** | Paste or pick a UPI transaction history screenshot—on-device OCR extracts rows, ignores `Failed` / `Pending` entries, and discards the image immediately. |
| **🔁 Smart Deduplication** | Deterministic hashing ensures a transaction captured by both SMS and a screenshot is **never counted twice**. |
| **⚡ Offline-First Architecture** | Powered by Room Database. Every screen opens instantaneously with zero internet required. |
| **☁️ ₹0 Google Backup & Sync** | Sign in with Google to sync structured ledger rows (amount, merchant, direction, timestamp) to Cloud Firestore—never raw SMS text or images. |

---

## 🧠 How It Works

```mermaid
flowchart LR
    A[📩 Bank SMS] --> C{Scam & Sender Gate}
    B[📸 UPI History Screenshot] --> D[On-Device ML Kit OCR]
    C -->|Verified| E[Deduplication Hash]
    C -->|Suspicious| Q[⚠️ Needs Review]
    D -->|Status Filtered| E
    E --> F[(Room Local DB)]
    F <-->|Optional Sync| G[(Firebase Firestore)]

    
