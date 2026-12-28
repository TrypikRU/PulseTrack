# Производительность PulseTrack

## Замеры на Pixel 6 Pro

27 декабря 2026 года, Android 17 (API 37), 1440 × 3120, USB. Macrobenchmark запускал отдельную сборку `.perf` на основе release с пустой историей и встроенным каталогом. Отладчик не подключался.

Сравнивались два режима компиляции одного APK по пять холодных запусков. В таблице приведены медианы в миллисекундах, в скобках указан диапазон. Профиль включает правила приложения и библиотек.

| Метрика | None | Partial с обязательным Baseline Profile | Изменение медианы |
|---|---:|---:|---:|
| Первый кадр (TTID) | 228,6 (224,3–239,0) | 197,1 (179,9–208,1) | −13,8% |
| Готовность экрана (TTFD) | 370,8 (355,6–374,3) | 247,3 (225,8–282,6) | −33,3% |

Приложение сообщает о готовности после загрузки состояния или получения ошибки. Эти замеры характеризуют влияние компиляции по профилю. Для сравнения версий кода нужно повторить сценарии на обеих версиях.

Три прохода с прогретым приложением и профилем включали обзор, тренировки, прокрутку каталога, возврат, недельную статистику, касание и перемещение по графику, недельный календарь и возврат на обзор. Медиана составила 330 кадров за проход.

| Время, мс | P50 | P90 | P95 | P99 |
|---|---:|---:|---:|---:|
| Работа CPU над кадром | 6,7 | 17,1 | 21,5 | 26,3 |
| Превышение срока показа кадра | −1,7 | 9,8 | 14,9 | 25,2 |

Положительное превышение означает опоздание. В длинном сценарии остаются задержки. Для локализации стоит измерять переходы и жесты по отдельности. Медианы пиков памяти в КБ составили 56 438 для heap, 147 208 для GPU, 126 208 для анонимного RSS и 219 760 для файлового RSS. Эти значения нельзя складывать.

Отдельная запись Compose Tracing в Perfetto подтвердила события Trends и WeeklyBars при навигации. Запись велась отдельно от замеров времени. Отчёт компилятора показывает возможность пропуска 208 из 290 функций Compose в feature/workout. Реальное число пропусков зависит от изменений состояния.

## Синтетические проверки в debug

- Room, 1 000 тренировок, 5 000 упражнений и 20 000 подходов. Медиана пяти чтений полного снимка составила 117,580 мс, выборки текущей тренировки — 7,810 мс. Схема базы сохранена.
- График, 86 400 отсчётов, программный Canvas 1080 × 360, три прогрева и девять измерений. После объединения точек в одном пикселе для рисования осталось 4 320 точек. Множество занятых пикселей совпало. Медиана подготовки выросла с 11,567 до 15,730 мс, рисования снизилась с 271,513 до 16,254 мс. Расчёты статистики используют исходные данные. Тест измеряет рисование в bitmap и не определяет частоту кадров дисплея.

## Повторный запуск в PowerShell

Из корня проекта подключите один разблокированный телефон или задайте `$env:ANDROID_SERIAL`. Используйте чистую тестовую установку без личных записей. Для запуска с готовыми профилями пропустите блок обновления профилей.

```powershell
$adb = "$env:LOCALAPPDATA\Android\sdk\platform-tools\adb.exe"
$runner = 'com.example.pulsetrack.benchmark/androidx.test.runner.AndroidJUnitRunner'
.\gradlew.bat :app:assembleBenchmark :benchmark:assembleBenchmark
& $adb install -r -t app/build/outputs/apk/benchmark/app-benchmark.apk
& $adb install -r -t benchmark/build/outputs/apk/benchmark/benchmark-benchmark.apk
```

### Обновление профилей

После успешного завершения обоих тестов генератора скрипт отбирает правила PulseTrack, объединяет флаги и записывает файлы в app/src/main. В этом запуске получено 1 270 правил startup и 2 016 правил baseline. В release APK проверено наличие assets/dexopt/baseline.prof.

```powershell
& $adb shell am instrument -w -e class com.example.pulsetrack.benchmark.ProfileGenerator $runner
.\benchmark\Update-Profiles.ps1
.\gradlew.bat :app:assembleBenchmark :app:assembleRelease
& $adb install -r -t app/build/outputs/apk/benchmark/app-benchmark.apk
```

### Измерения

Скопируйте результаты до следующего запуска тестов. Каталог build исключён из Git.

```powershell
& $adb shell am instrument -w -e class com.example.pulsetrack.benchmark.PerformanceTest $runner
& $adb pull /sdcard/Android/media/com.example.pulsetrack.benchmark benchmark/build/results
.\gradlew.bat -PisolatedTests=true "-Pandroid.testInstrumentationRunnerArguments.class=com.example.pulsetrack.DatabasePerformanceTest,com.example.pulsetrack.ChartPerformanceTest" :app:connectedDebugAndroidTest
& $adb logcat -d -s PulseTrackRoom:I ChartPerformance:I
.\gradlew.bat -PcomposeReports=true :feature:workout:compileDebugKotlin
.\gradlew.bat :app:assembleDebug
```

Отчёты компилятора сохраняются в feature/workout/build/compose-reports и compose-metrics. Для анализа иерархии в Layout Inspector используйте отладочную сборку отдельно от измерений.
