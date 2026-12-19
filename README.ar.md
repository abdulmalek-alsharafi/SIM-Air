<div dir="rtl">

<p align="center">
  <img src="res/mipmap-xxxhdpi/ic_launcher.png" width="96" alt="أيقونة SIM Air">
</p>

<h1 align="center">SIM Air</h1>
<p align="center">اضبط رمز الدولة ومعلومات المشغّل لكل شريحة على حدة في أندرويد.</p>
<p align="center">
  <a href="https://github.com/abdulmalek-alsharafi/SIM-Air/releases/latest"><img alt="أحدث إصدار" src="https://img.shields.io/github/v/release/abdulmalek-alsharafi/SIM-Air?style=flat-square&amp;color=3289d5"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-27855e?style=flat-square">
  <a href="LICENSE"><img alt="Apache 2.0" src="https://img.shields.io/badge/License-Apache--2.0-596675?style=flat-square"></a>
</p>
<p align="center">
  <a href="https://github.com/abdulmalek-alsharafi/SIM-Air/releases/latest"><strong>تنزيل أحدث APK</strong></a> ·
  <a href="https://github.com/abdulmalek-alsharafi/SIM-Air/releases">كل الإصدارات</a> ·
  <a href="https://github.com/abdulmalek-alsharafi/SIM-Air/issues">الإبلاغ عن مشكلة</a> ·
  <a href="README.md">English</a>
</p>

## عن هذه النسخة

هذه هي **النسخة العربية/الإنجليزية** من SIM Air، ويصونها
[@abdulmalek-alsharafi](https://github.com/abdulmalek-alsharafi). وهي مبنية على
المشروع الأصلي من [@ken-0819](https://github.com/ken-0819/SIM-Air) (الإصدار 3.0.0).

ما الذي تغيّر في هذه النسخة (الإصدار 3.1.0):

- **حُذفت الصينية بالكامل واستُبدلت بالإنجليزية** لغةً أساسية للتطبيق — هذا
  استبدال كامل، لا إضافة لغة.
- **تعريب كامل** مع اتجاه صحيح من اليمين إلى اليسار في كل الواجهة والإعدادات.
- توجد لغتان فقط: **الإنجليزية والعربية**. يتبع التطبيق لغة الجهاز افتراضيًا
  (الجهاز العربي يحصل على العربية، وأي لغة جهاز أخرى تحصل على الإنجليزية)،
  ويوجد مبدّل لغة في الإعدادات يتيح الاختيار بين: حسب لغة الجهاز / العربية /
  English في أي وقت.
- حُذفت شاشة التبرع داخل التطبيق (مع رمز QR الخاص بها).
- فحص التحديثات يشير إلى إصدارات هذه النسخة لا إصدارات المشروع الأصلي.

لأن هذه النسخة موقّعة بمفتاح مختلف، **لا يمكن تثبيتها فوق** النسخة الرسمية
الأصلية (ولا العكس). احذف النسخة الأخرى أولًا، ولا تدع نسختين تديران فتحة
الشريحة نفسها في الوقت نفسه.

## الانتقال من NRFR Pro

أُعيدت تسمية NRFR Pro إلى **SIM Air** بدءًا من الإصدار 3.0.0. يستخدم الإصدار
الجديد اسم حزمة مستقلًا هو `com.simair.app`، ويُثبَّت كتطبيق جديد، ولا ينقل
تلقائيًا إعدادات النسخة القديمة أو أذوناتها أو نسخها الاحتياطية.

1. في النسخة القديمة، أوقف «الاستعادة التلقائية بعد إعادة التشغيل» واضغط
   «استعادة» لكل فتحة شريحة عدّلتها.
2. تأكد من عودة المعلومات الأصلية، ثم افتح SIM Air وامنح الإذن من جديد واضبط
   الفتحات التي تحتاجها.
3. بعد التأكد من عمل النسخة الجديدة بشكل صحيح، يمكنك حذف النسخة القديمة.
   تجنّب أن يدير التطبيقان فتحة الشريحة نفسها في الوقت نفسه.

## الاستخدام لأول مرة

1. نزّل ملف APK من [أحدث إصدار](https://github.com/abdulmalek-alsharafi/SIM-Air/releases/latest)
   وثبّته. الحد الأدنى لإصدار النظام: أندرويد 8.0 (API 26).
2. اختر طريقة التفويض. في جهاز غير مروّت، شغّل
   [Shizuku](https://github.com/RikkaApps/Shizuku) أولًا، ثم اضغط بطاقة الحالة
   في أعلى SIM Air للتفويض. وفي جهاز مروّت، اختر «Root الأصلي» في محرك
   الصلاحيات وامنح الإذن.
3. اختر **SIM 1** أو **SIM 2**، ثم اضبط «الدولة / المنطقة» و«المشغّل
   المستهدف». وإذا احتجت إلى إدخال القيم يدويًا، افتح «معلمات مخصصة».
4. اضغط «تطبيق الآن» وتحقق من نتيجة القراءة الراجعة. وللتراجع، اختر الفتحة
   المقابلة واضغط «استعادة» ثم أكّد.

## الأوضاع والقيود

| الخيار | وظيفته |
| --- | --- |
| وضع التوافق | يضبط رمز الدولة واسم المشغّل ومعلومات مشابهة مع الحفاظ على MCC/MNC الأصليين. أوقف «وضع التخفّي العميق» لاستخدامه. |
| وضع التخفّي العميق | يعيد أيضًا كتابة MCC/MNC وCarrierId. قد يؤثر هذا في شبكة الجوال؛ فقد تنخفض بعض الشبكات من 5G إلى 4G مثلًا. |
| الاستعادة التلقائية بعد إعادة التشغيل | بعد إعادة تشغيل الجهاز، ينتظر جاهزية Root أو Shizuku ثم يعيد تطبيق آخر إعداداتك. |

يضبط SIM Air إعدادات المشغّل داخل أندرويد. وهو لا يغيّر عنوان IP العام، ولا
موقع GPS، ولا المشغّل الذي يتصل به جهازك فعليًا. قد تختلف النتائج باختلاف
النظام والنطاق الأساسي، وقد يستمر شريط الحالة في عرض الاسم الذي يبثّه برج
الخلية.

إذا واجهت مشكلة، فضمّن طراز جهازك وإصدار النظام وطريقة التفويض وخطوات إعادة
الإنتاج في [المشكلات](https://github.com/abdulmalek-alsharafi/SIM-Air/issues).
وقبل مشاركة السجلّات أو لقطات الشاشة، أخفِ المعلومات الشخصية مثل رقم هاتفك
وICCID.

## البناء من المصدر

تحتاج إلى Bash وPython 3 وJDK 17 ومنصة Android SDK 35 وأدوات البناء. تأكد من
وجود `aapt2` و`d8` و`apksigner` في PATH.

<div dir="ltr">

```bash
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
bash build.sh
```

</div>

عند أول بناء سيُطلب منك تعيين كلمة مرور للتوقيع المحلي؛ ويمكنك أيضًا تمريرها
عبر متغير البيئة `SIMAIR_STORE_PASS`. حافظ على ملف `scripts/simair.jks`
المولّد. يُكتب ملف APK في `dist/`، والنسخة الموقّعة ذاتيًا لا يمكن تثبيتها
فوق النسخة الموقّعة رسميًا.

يوجد سير عمل GitHub Actions ‏(`.github/workflows/build.yml`) يبني ملف APK عند
كل دفع ويرفعه كمنتج بناء.

## الأصل والترخيص

SIM Air مشروع مجتمعي غير رسمي مستوحى من مشروع Antkites
‏[Ackites/Nrfr](https://github.com/Ackites/Nrfr). المشروع الأصلي يصونه
[@ken-0819](https://github.com/ken-0819)، وهذه النسخة العربية/الإنجليزية
يصونها [@abdulmalek-alsharafi](https://github.com/abdulmalek-alsharafi).

هذا المشروع مرخّص بموجب [Apache License 2.0](LICENSE). شكرًا لمشروعي
[Shizuku-API](https://github.com/RikkaApps/Shizuku-API) و
[AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass)؛
راجع [NOTICE](NOTICE) لتراخيص الطرف الثالث وملخص التعديلات.

</div>
