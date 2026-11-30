# GitHub-এ TK Studio অটোমেটিক APK বিল্ড গাইড (বাংলা)

এই গাইডটি অনুসরণ করে আপনি **TK Studio (`0.6.8`)** প্রোজেক্ট GitHub-এ push করলেই স্বয়ংক্রিয়ভাবে Unit Test, Kotlin Compile এবং **Debug APK** তৈরি ও ডাউনলোড করতে পারবেন।

---

## ১. Workflow ফাইলটি কোথায় আছে এবং কী করে?

রিপোজিটরির রুট ফোল্ডারে Workflow ফাইলটি যুক্ত করা আছে:

- **ফাইলের অবস্থান**: `.github/workflows/android-ci.yml`
- **Workflow-এর নাম**: `TK Studio Android CI`

এই Workflow ফাইলটি নিচের কাজগুলো ধাপে ধাপে সম্পন্ন করে:
1. কোড চেকআউট করে (`actions/checkout@v5`)।
2. **JDK 21 (Temurin)** (`actions/setup-java@v5`), **Android SDK** (প্রি-ইনস্টল্ড `sdkmanager --sdk_root` দিয়ে `platforms;android-36`, `platforms;android-36.1`, `build-tools;36.0.0` ও SDK লাইসেন্স), এবং **Gradle 9.3.1** সেটআপ করে (`gradle/actions/setup-gradle@v5`)।
3. `.env.example` এবং `debug.keystore` নিরাপদভাবে নিশ্চিত করে (`debug.keystore.base64` ডিকোড করে, না থাকলে `keytool` দিয়ে স্বয়ংক্রিয়ভাবে `debug.keystore` তৈরি করে)।
4. GitHub CI-বান্ধব মেমোরি (`-Xmx3g`, `workers.max=2`, `--no-configuration-cache`) ব্যবহার করে পূর্ণ ইউনিট ও Robolectric টেস্ট চালায় (`:app:testDebugUnitTest`)।
5. Debug APK বিল্ড করে (`:app:assembleDebug`) এবং `apksigner` দিয়ে সিগনেচার যাচাই করে।
6. টেস্ট রিপোর্ট (`tk-studio-unit-test-reports`) এবং তৈরি হওয়া APK (`tk-studio-debug-apk`) GitHub Artifact হিসেবে আপলোড করে।

---

## ২. কোন কোন অবস্থায় বিল্ড অটোমেটিক শুরু হয়?

`.github/workflows/android-ci.yml` অনুযায়ী নিচের তিনটি ইভেন্টে বিল্ড চালু হয়:
- **`push`**: `main` অথবা `master` ব্রাঞ্চে নতুন কোড push করলে।
- **`pull_request`**: `main` অথবা `master` ব্রাঞ্চে Pull Request তৈরি/আপডেট হলে।
- **`workflow_dispatch`**: আপনি চাইলে GitHub Actions ট্যাব থেকে **Run workflow** বাটনে ক্লিক করে ম্যানুয়ালি যেকোনো সময় চালাতে পারবেন।

---

## ৩. GitHub Repository Settings ও Secrets

- **Debug CI-এর জন্য কোনো Secret দরকার নেই**: `TK Studio Android CI` শুধুমাত্র `permissions: contents: read` ব্যবহার করে এবং কোডে কোনো হার্ডকোডেড টোকেন বা পাসওয়ার্ড নেই। তাই রিপোজিটরি আপলোড করার সাথে সাথেই এটি নিরাপদভাবে চলবে।
- **Actions চালু আছে কি না যাচাই করুন**:
  1. GitHub-এ আপনার রিপোজিটরি খুলুন।
  2. **Settings -> Actions -> General** অপশনে যান।
  3. **Allow all actions and reusable workflows** সিলেক্ট করে **Save** দিন।
- *(ঐচ্ছিক — ভবিষ্যতে Signed Release APK চাইলে)*:
  `app/build.gradle.kts` অনুযায়ী রিলিজ বিল্ডের জন্য আপনার নিজস্ব আপলোড কীস্টোর (`my-upload-key.jks`) এবং **Repository Secrets** হিসেবে `STORE_PASSWORD` ও `KEY_PASSWORD` প্রয়োজন হবে। এগুলো কখনোই কোডে বা গিট রিপোজিটরিতে commit করবেন না—শুধুমাত্র **Settings -> Secrets and variables -> Actions** এ সংরক্ষণ করবেন।

---

## ৪. কীভাবে কোড Push করলে অটো বিল্ড শুরু হবে?

আপনার কম্পিউটার/টার্মিনাল থেকে নিচের কমান্ডগুলো চালান (প্রথমবার হলে আপনার GitHub repo URL যোগ করে নিন):

```bash
git status
git add .
git commit -m "Update TK Studio workspace"
git push origin main
```

*(আপনার ডিফল্ট ব্রাঞ্চ `master` হলে `main`-এর জায়গায় `master` লিখুন।)*

---

## ৫. Build Status এবং Step-by-Step Logs কীভাবে দেখবেন?

1. GitHub রিপোজিটরির উপরের মেনু থেকে **Actions** ট্যাবে যান।
2. বাম পাশে **TK Studio Android CI** সিলেক্ট করুন।
3. আপনার সর্বশেষ commit মেসেজের পাশে একটি চিহ্ন দেখাবে:
   - **হলুদ বৃত্ত**: বিল্ড এখনো চলছে।
   - **সবুজ টিক (✓)**: সব টেস্ট ও APK বিল্ড সফল হয়েছে।
   - **লাল ক্রস (✕)**: কোথাও এরর হয়েছে।
4. রানটির ওপর ক্লিক করুন এবং **Build, Unit Test & Debug APK** জবে ঢুকে প্রতিটি ধাপের বিস্তারিত লগ দেখতে পারবেন।

---

## ৬. তৈরি হওয়া Debug APK কোথা থেকে ডাউনলোড করবেন?

বিল্ড সবুজ (✓) হয়ে গেলে একই Workflow রান পেজের নিচের দিকে **Artifacts** সেকশনে দুটি জিপ ফাইল পাবেন:
1. **`tk-studio-debug-apk`** -> এটি ডাউনলোড করে unzip করলে ভেতরে `app-debug.apk` পাবেন (এটি সরাসরি Android ফোনে ইনস্টল ও টেস্ট করা যায়)।
2. **`tk-studio-unit-test-reports`** -> এটিতে Gradle HTML টেস্ট রিপোর্ট থাকে।

---

## ৭. বিল্ড Fail হলে কীভাবে Error ধরবেন ও Re-run করবেন?

- **Error দেখা**: লাল চিহ্নযুক্ত ধাপটি (যেমন `Run JVM Unit Tests`, `Verify Kotlin Compilation`, বা `Build Debug APK`) ক্লিক করে খুলুন। লাল অক্ষরের Error লাইনের ঠিক উপরে আসল কারণ ও ফাইল/লাইন নম্বর দেওয়া থাকে।
- **Re-run করা**:
  - অস্থায়ী নেটওয়ার্ক/ক্যাশ সমস্যার ক্ষেত্রে ডানদিকের উপরের **Re-run jobs -> Re-run all jobs** বাটনে ক্লিক করুন।
  - নতুন করে সরাসরি চালাতে **Actions -> TK Studio Android CI -> Run workflow** ব্যবহার করুন।

---

## ৮. ভবিষ্যতে Trigger Branch কীভাবে পরিবর্তন করবেন?

যদি আপনি `develop` বা অন্য কোনো ব্রাঞ্চে push করলেও অটো বিল্ড চান, তবে `.github/workflows/android-ci.yml` ফাইলের ৩–৮ নম্বর লাইন নিচের মতো করে পরিবর্তন করুন:

```yaml
on:
  workflow_dispatch:
  push:
    branches: [ "main", "master", "develop" ]
  pull_request:
    branches: [ "main", "master", "develop" ]
```

এরপর পরিবর্তনটি commit করে push করলেই নতুন ব্রাঞ্চগুলোর জন্যও অটো বিল্ড চালু হয়ে যাবে।
