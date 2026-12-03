# GitHub-এ TK Studio অটোমেটিক APK বিল্ড গাইড (বাংলা)

এই গাইডটি অনুসরণ করে আপনি **TK Studio (`0.6.8`)** প্রোজেক্ট GitHub-এ push করলেই স্বয়ংক্রিয়ভাবে সব Unit Test (`ExampleUnitTest`, `AuditVerificationTest`, `ToolchainEnginesTest`, `EndToEndEnginesAuditTest` এবং অনলাইন `ExampleRobolectricTest`), Kotlin Compile এবং **Debug APK** তৈরি ও ডাউনলোড করতে পারবেন।

---

## ১. Workflow ফাইলটি কোথায় আছে এবং কী করে?

রিপোজিটরির রুট ফোল্ডারে Workflow ফাইলটি যুক্ত করা আছে:

- **ফাইলের অবস্থান**: `.github/workflows/android-ci.yml`
- **Workflow-এর নাম**: `TK Studio Android CI`

এই Workflow ফাইলটি দুটি আলাদা জবের মাধ্যমে নিচের কাজগুলো সম্পন্ন করে:
1. **Checkout ও JDK/Gradle**: কোড চেকআউট (`actions/checkout@v5`), **JDK 21 (Temurin)** (`actions/setup-java@v5`), এবং **Gradle 9.3.1** (`gradle/actions/setup-gradle@v5`) সেটআপ করে।
2. **Android SDK 36 সেটআপ**: সরাসরি প্রি-ইনস্টল্ড `sdkmanager --sdk_root` ব্যবহার করে `platform-tools`, `platforms;android-36`, `platforms;android-36.1`, এবং `build-tools;36.0.0` ইনস্টল ও SDK লাইসেন্স গ্রহণ করে।
3. **Keystore ও Env সুরক্ষা**: `.env.example` নিশ্চিত করে এবং `debug.keystore.base64` ডিকোড করে (না থাকলে `keytool` দিয়ে স্বয়ংক্রিয়ভাবে `debug.keystore` তৈরি করে)।
4. **Job 1 (`build-apk`)**: `:app:assembleDebug` দিয়ে **Debug APK** তৈরি করে, `apksigner verify --verbose` ও `zipalign -c -v 4` দিয়ে সিগনেচার/অ্যালাইনমেন্ট যাচাই করে, SHA-256 প্রিন্ট করে এবং `tk-studio-debug-apk` Artifact হিসেবে আপলোড করে।
5. **Job 2 (`unit-tests`)**: `~/.m2/repository` ক্যাশ ব্যবহার করে পূর্ণ `:app:testDebugUnitTest` (সব Unit, Security, Toolchain, End-to-End ও Robolectric SDK 36 UI টেস্ট) চালায় এবং `tk-studio-unit-test-reports` Artifact আপলোড করে।

---

## ২. কোন কোন অবস্থায় বিল্ড অটোমেটিক শুরু হয়?

`.github/workflows/android-ci.yml` অনুযায়ী নিচের তিনটি ইভেন্টে বিল্ড চালু হয়:
- **`push`**: `main` অথবা `master` ব্রাঞ্চে নতুন কোড push করলে।
- **`pull_request`**: `main` অথবা `master` ব্রাঞ্চে Pull Request তৈরি/আপডেট হলে।
- **`workflow_dispatch`**: আপনি চাইলে GitHub Actions ট্যাব থেকে **Run workflow** বাটনে ক্লিক করে ম্যানুয়ালি যেকোনো সময় চালাতে পারবেন।

---

## ৩. GitHub Repository Settings ও Secrets

- **Debug CI-এর জন্য কোনো Secret দরকার নেই**: `TK Studio Android CI` শুধুমাত্র `permissions: contents: read` ব্যবহার করে এবং কোডে কোনো হার্ডকোডেড টোকেন বা পাসওয়ার্ড নেই।
- **Actions চালু আছে কি না যাচাই করুন**:
  1. GitHub-এ আপনার রিপোজিটরি খুলুন।
  2. **Settings -> Actions -> General** অপশনে যান।
  3. **Allow all actions and reusable workflows** সিলেক্ট করে **Save** দিন।
- *(ঐচ্ছিক — ভবিষ্যতে Play Store Signed Release APK চাইলে)*:
  `app/build.gradle.kts` অনুযায়ী রিলিজ বিল্ডের জন্য আপনার নিজস্ব আপলোড কীস্টোর (`my-upload-key.jks` বা `KEYSTORE_PATH`) এবং **Repository Secrets** হিসেবে `STORE_PASSWORD` ও `KEY_PASSWORD` প্রয়োজন হবে। এগুলো কখনোই কোডে commit করবেন না—শুধুমাত্র **Settings -> Secrets and variables -> Actions** এ সংরক্ষণ করবেন।

---

## ৪. কীভাবে কোড Push করলে অটো বিল্ড শুরু হবে?

আপনার কম্পিউটার/টার্মিনাল থেকে নিচের কমান্ডগুলো চালান:

```bash
git status
git add .
git commit -m "Complete final audit, fixes & end-to-end verification tests"
git push origin main
```

*(আপনার ডিফল্ট ব্রাঞ্চ `master` হলে `main`-এর জায়গায় `master` লিখুন।)*

---

## ৫. Build Status এবং Step-by-Step Logs কীভাবে দেখবেন?

1. GitHub রিপোজিটরির উপরের মেনু থেকে **Actions** ট্যাবে যান।
2. বাম পাশে **TK Studio Android CI** সিলেক্ট করুন।
3. আপনার সর্বশেষ commit মেসেজের পাশে চিহ্ন দেখাবে:
   - **হলুদ বৃত্ত**: বিল্ড চলছে।
   - **সবুজ টিক (✓)**: **Build & Verify Debug APK** ও **Run Unit, Security & Robolectric Tests** সফল হয়েছে।
   - **লাল ক্রস (✕)**: কোনো ধাপে এরর হয়েছে।
4. রানটির ওপর ক্লিক করে প্রতিটি ধাপের সম্পূর্ণ লগ দেখতে পারবেন।

---

## ৬. তৈরি হওয়া Debug APK কোথা থেকে ডাউনলোড করবেন?

বিল্ড সবুজ (✓) হয়ে গেলে একই Workflow রান পেজের নিচের দিকে **Artifacts** সেকশনে দুটি জিপ ফাইল পাবেন:
1. **`tk-studio-debug-apk`** -> ডাউনলোড করে unzip করলে ভেতরে `app-debug.apk` পাবেন (সরাসরি Android ফোনে ইনস্টল করা যাবে)।
2. **`tk-studio-unit-test-reports`** -> এটিতে Gradle HTML টেস্ট রিপোর্ট থাকে।

---

## ৭. বিল্ড Fail হলে কীভাবে Error ধরবেন ও Re-run করবেন?

- **Error দেখা**: লাল চিহ্নযুক্ত ধাপটি (`Build Debug APK` অথবা `Run JVM Unit & Robolectric Tests`) ক্লিক করে খুলুন।
- **Re-run করা**:
  - অস্থায়ী নেটওয়ার্ক সমস্যার ক্ষেত্রে ডানদিকের উপরের **Re-run jobs -> Re-run all jobs** বাটনে ক্লিক করুন।
  - নতুন করে সরাসরি চালাতে **Actions -> TK Studio Android CI -> Run workflow** ব্যবহার করুন।

---

## ৮. Trigger Branch কীভাবে পরিবর্তন করবেন?

যদি আপনি `develop` বা অন্য কোনো ব্রাঞ্চে push করলেও অটো বিল্ড চান, তবে `.github/workflows/android-ci.yml` ফাইলের `on:` অংশ নিচের মতো করে পরিবর্তন করুন:

```yaml
on:
  workflow_dispatch:
  push:
    branches: [ "main", "master", "develop" ]
  pull_request:
    branches: [ "main", "master", "develop" ]
```

এরপর পরিবর্তনটি commit করে push করলেই নতুন ব্রাঞ্চগুলোর জন্যও অটো বিল্ড চালু হয়ে যাবে।
