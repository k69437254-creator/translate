# دليل إصدار APK وتثبيته — Lumen Lingua

## ما الذي تنزله من GitHub Actions؟

تنزّل GitHub artifact بصيغة ZIP باسم `lumen-lingua-installers`. يحتوي هذا الـZIP على ملف APK لـARM64 وملف APK لـARM32 و`SHA256SUMS`. لا تثبّت ZIP ولا تعِد تسميته إلى APK.

استخدم:

```bash
bash tools/extract_install_apk.sh ~/storage/downloads/lumen-lingua-installers.zip
```

الأداة تختار ABI من `ro.product.cpu.abilist`، تتحقق من checksum وZIP ووجود signing block، ثم تفتح APK الصحيح بمثبت Android.

## رسائل التثبيت الشائعة

- `INSTALL_FAILED_UPDATE_INCOMPATIBLE`: التوقيع الحالي لا يطابق التوقيع السابق. أعد بناء الإصدارات المقبلة بنفس JKS عبر الأسرار الأربعة الموضحة في README. لا تحذف التطبيق قبل نسخ النموذج والبيانات.
- `There was a problem parsing the package`: غالبًا جرى فتح artifact ZIP بدل APK، أو نُقل ملف ناقص. أعد تنزيل artifact وشغّل أداة الاستخراج.
- `INSTALL_FAILED_NO_MATCHING_ABIS`: اختر APK المطابق لمعمارية الهاتف. أداة الاستخراج تختار ARM64 أولًا إذا كان مدعومًا وإلا ARM32.
- `INSTALL_FAILED_VERSION_DOWNGRADE`: لا تثبّت APK برقم إصدار أقل من الموجود. هذه الحزمة ترفع versionCode إلى 4.

## التوقيع

يتحقق GitHub CI من التوقيع باستخدام `apksigner verify`. لا تُشارك JKS أو Base64 أو كلمات المرور. استخدام debug fallback يبقي كل APK صالحًا للتثبيت، لكنه لا يضمن أن يكون مفتاح التشغيل القادم هو نفسه.
