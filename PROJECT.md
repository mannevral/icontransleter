# MorphIcon (Theme & Icon Pack Converter)

## Описание и цель проекта
**MorphIcon** — полнофункциональный Android-конвертер тем оформления и наборов иконок без необходимости ПК и root-прав.
- Конвертация между форматами:
  - `.mtz` (HyperOS / MIUI) -> `.apk` (Nova, Pixel, Lawnchair, Smart Launcher и др.)
  - `.zth` (HiOS / XOS) -> `.apk`
  - `.apk` -> `.mtz`
  - `.zth` <-> `.mtz` (полноценная двусторонняя конвертация с обратной совместимостью)
- **Сборки**:
  - **Full** (`MorphIcon.apk`) — полная версия со всеми режимами конвертации (.apk, .mtz, .zth).
  - **Beta** (`MorphIcon-Beta.apk`) — сфокусированная версия для прямого преобразования .mtz/.zth исключительно в лаунчер-паки .apk.
- **Стек**: Kotlin, Jetpack Compose, Material Design 3, Coroutines, Android Binary XML/Arsc Parser, ZipAligner, ApkSignerHelper.

## Структура проекта
```
MorphIcon/
├── app/
│   ├── src/main/
│   │   ├── java/com/beforov/zthconverter/
│   │   │   ├── logic/
│   │   │   │   ├── ZthConverter.kt          # Основной движок конвертации в APK и инжектор слотов
│   │   │   │   ├── UniversalThemeConverter.kt # Двусторонняя конвертация MTZ <-> ZTH и APK
│   │   │   │   ├── MtzTransformEngine.kt    # Генерация шейдеров и бинарных XML
│   │   │   │   ├── BinaryXmlModifier.kt     # Модификатор бинарных манифестов и resources.arsc
│   │   │   │   ├── IconProcessor.kt         # Цветовые фильтры и эффекты
│   │   │   │   ├── ApkSignerHelper.kt       # Подпись сгенерированных APK v1/v2/v3
│   │   │   │   └── ZipAligner.kt            # 4-байтовое выравнивание ZIP
│   │   │   └── ui/
│   │   │       ├── MainScreen.kt            # Главный интерфейс приложения (Full / Beta)
│   │   │       └── ManualMappingDialog.kt   # Сканирование реальных установленных приложений и выбор иконок
│   │   └── assets/
│   │       ├── app_slots_config.json        # Базовые алиасы и сопоставления приложений
│   │       ├── distinct_safe_slots.json     # 104 безопасных слота шаблона
│   │       ├── package_components_cache.json # Кэш ComponentInfo популярных приложений
│   │       ├── base_strings_Il.json         # Пул строк Il.xml для динамического бинарного XML
│   │       ├── rest_data_only.bin           # Бинарные данные нод Il.xml
│   │       └── template_base.zip            # Базовый шаблон икон-пака
└── .github/workflows/android.yml            # CI: сборка Full и Beta APK
```

## Ключевые возможности и архитектурные решения
1. **Динамический сканер установленных приложений (`ManualMappingDialog`)**:
   - Сканирует реальные лаунчер-приложения на смартфоне через `PackageManager` (`CATEGORY_LAUNCHER`), отображает системные миниатюры и статус привязанной иконки темы.
   - Поддерживает ручной выбор любой иконки из архива для любого установленного приложения.
2. **Изоляция RuStore от Google Play**:
   - `RuStore` вынесен в отдельный выделенный слот `oneplus_vip` (`ru.vk.store`), полностью независимый от `market` (`com.android.vending`).
3. **Защита системных слотов и точный маппинг YouTube**:
   - Добавлена поддержка `app.revanced.android.youtube` и оригинального YouTube.
   - Динамический аллокатор гарантирует защиту системных слотов от случайного перетирания неизвестными пакетами.
4. **Чистый селектор иконок без мусора**:
   - При парсинге `.mtz` и `.zth` полностью исключены бутанимации (`boots/bootanimation.zip`), шрифты, элементы навигации и статусбара (`com.android.systemui`, `miui.systemui.plugin`), маски папок и стрелки часов.
5. **Двусторонняя конвертация ZTH <-> MTZ**:
   - При конвертации в `.mtz` иконки дублируются в `res/drawable-xxhdpi/` и корень архива `icons`.
   - При конвертации в `.zth` сохраняются оригинальные имена, шорткаты и имена HiOS/XOS со скруглением в squircle (22%).

## Текущее состояние / Релизы
- [x] v1.0.0 — Первый официальный релиз универсального конвертера.
- [x] v1.1.0 — Сканирование реальных установленных приложений, защита слота YouTube/плеера, разделение RuStore и Play Store, создание отдельного Beta-флейвора.


## MorphIcon+ — fork changes
- Generated fallback icons for installed launcher apps fill only remaining safe template slots; each generated icon is linked through `appfilter.xml` and binary `Il.xml`.
- Fallback icons are accent-tinted by default, independently from the optional global effect.
- Accent is read from Android `system_accent1_500` on Android 12+; custom `#RRGGBB` overrides it.
- `iconScale` scales the bitmap content around its center while preserving the original canvas dimensions.
