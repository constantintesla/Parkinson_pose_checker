# Parkinson pose checker

Предсъёмочная проверка кадра: **Parkinbson_pose_checker** (Vite + MediaPipe в браузере) и **Android-прототип** (Kotlin + CameraX + MediaPipe Tasks).

- Веб: [`web/`](web/) — запись WebM после стабильного «ОК».
- Android: [`android/`](android/) — камера, те же правила и `framing_tests.json`; запись пока не реализована (см. `android/README.md`).

---

## Веб-MVP

Предсъёмочная проверка кадра в браузере: выбор клинической пробы, камера, **MediaPipe** (Pose / Face), правила кадрирования с гистерезисом, запись **WebM** после стабильного сигнала «ОК».

Исходный код: каталог [`web/`](web/).

### Требования (веб)

- Node.js 18+ (рекомендуется LTS).
- Современный браузер с поддержкой `getUserMedia`, WebAssembly и (для первого запуска) доступом в интернет для **CDN** (WASM и модели MediaPipe).

---

## Быстрый старт

```bash
cd web
npm install
npm run dev
```

Откройте URL из консоли (часто `http://localhost:5173`). Камера работает на **localhost** или **HTTPS**.

Сборка:

```bash
cd web
npm run build
npm run preview
```

---

## Структура репозитория

| Путь | Назначение |
|------|------------|
| [`web/`](web/) | Веб-MVP (Vite, TypeScript). |
| [`android/`](android/) | Нативный Android-прототип (Kotlin). Подробнее: [`android/README.md`](android/README.md). |

---

## Структура веб-проекта (`web/`)

| Путь | Назначение |
|------|------------|
| `web/src/main.ts` | Точка входа: поиск `#app`, вызов `mountApp`. |
| `web/src/ml/vision.ts` | Инициализация Pose / Face, извлечение результатов. |
| `web/src/ml/squareFrame.ts` | Рисование центрального квадратного кропа в canvas. |
| `web/src/framing/types.ts` | Типы проб и результата размещения. |
| `web/src/framing/geometry.ts` | Геометрические и скоринговые утилиты (0..1). |
| `web/src/framing/hysteresis.ts` | Окно стабильности «ОК» для кнопки записи. |
| `web/src/framing/rules.ts` | Оценка кадра по спецификации пробы. |
| `web/src/ui/poseCoordMap.ts` | Перевод координат из кропа в полный кадр. |
| `web/src/ui/poseSmoothing.ts` | Сглаживание координат для оверлея. |
| `web/src/ui/frameGuideOverlay.ts` | SVG: рамки, подсказки, скелет. |
| `web/public/framing_tests.json` | Список проб и параметров. |

---

## Поток данных (высокий уровень)

1. **`mountApp`** строит интерфейс, подгружает `framing_tests.json`, создаёт `PlacementHysteresis` и `FrameGuideOverlay`.
2. При включении камеры запрашивается поток, подгружается нужная модель (`getPoseLandmarker` или `getFaceDetector`).
3. В **`requestAnimationFrame`** вызывается **`inferFrame`** (не чаще чем раз в 100 ms): видео копируется в квадратный canvas (**`drawVideoCenterSquare`**), на нём **`detectForVideo`**.
4. Для pose: **`extractPoseLandmarks`** → **`evaluatePlacement`**; для face: **`extractFaceBoxNorm`** → **`evaluatePlacement`**.
5. Результат обновляет текст статуса, гистерезис и оверлей (**`setSignal`**, **`setPoseLandmarks`** при pose).
6. Когда в окне из 10 кадров не менее 8 «ОК», **`isStableOk`** разрешает запись через **`MediaRecorder`**.

Координаты pose на входе в правила — в **системе квадратного кропа** (0..1). Оверлей для отрисовки скелета переводит их в координаты полного кадра через **`mapLandmarksSquareToFull`**.

---

## Конфигурация: `web/public/framing_tests.json`

Массив объектов **`FramingTestSpec`**. Поля:

| Поле | Тип | Описание |
|------|-----|----------|
| `id` | `string` | Уникальный идентификатор пробы (в имени файла записи). |
| `title` | `string` | Подпись в выпадающем списке. |
| `detector` | `"pose"` \| `"face"` \| `"pose_hands"` | Какая модель и какая ветка правил. |
| `hint` | `string` | Подсказка под списком и текст по умолчанию при «не ОК». |
| `poseProfile` | `"full_body"` \| `"torso_sit"` \| `"feet_lower"` | Только для `detector: "pose"`: набор ключевых точек и логика. |
| `handMode` | `"either_wrist"` \| `"close_wrist"` \| `"single_dominant_wrist"` | Только для `pose_hands`. |
| `minPoseLikelihood` | `number` (опц.) | Минимальная «видимость» BlazePose для учёта точки (по умолчанию задаётся в коде правил). |
| `margin` | `number` (опц.) | Внутреннее поле кадра в нормализованных координатах (отступ от края 0..1). |
| `minFaceRelativeSize` | `number` (опц.) | Минимальная площадь лица \(w \times h\) в кропе для `face`. |
| `maxFaceRelativeSize` | `number` (опц.) | Максимальная площадь лица для `face`. |

---

## Справочник по методам и типам

### `web/src/main.ts`

| Символ | Описание |
|--------|----------|
| *(нет экспортов)* | Импортирует `mountApp`, находит `#app`, вызывает `void mountApp(root)` если элемент есть. |

---

### `web/src/app.ts`

| Функция / замыкание | Сигнатура / роль |
|---------------------|------------------|
| **`loadTests`** | `() => Promise<FramingTestSpec[]>` — `fetch("/framing_tests.json")`, при ошибке сети/HTTP бросает `Error("framing_tests.json")`. |
| **`el`** | `<K>(tag, className?, text?) => HTMLElementTagNameMap[K]` — фабрика DOM-элементов с опциональным классом и текстом. |
| **`mountApp`** | `(root: HTMLElement) => Promise<void>` — асинхронно монтирует всё приложение в `root`: загрузка проб, UI, обработчики камеры/записи/смены пробы, цикл `inferFrame` + гистерезис. |

Внутри **`mountApp`** (для понимания поведения, не экспорт):

- **`applyStatus(r)`** — кладёт `r.signal === "ok"` в гистерезис, обновляет классы статуса, текст стабильности, `btnRec.disabled`, вызывает `frameGuide.setSignal`.
- **`inferFrame`** — throttle 100 ms; рисует квадратный кроп; по `spec.detector` вызывает Face или Pose; при ошибке ML — статус «bad», лог в консоль; иначе `evaluatePlacement`, `applyStatus`, обновление скелета.
- **`loop`** — `requestAnimationFrame`: пока есть `stream` и не идёт запись, вызывает `inferFrame`.

---

### `web/src/ml/vision.ts`

Константы (не экспорт): URL WASM `@mediapipe/tasks-vision`, lite-модель pose, short-range face `.tflite`. Оба детектора создаются с **`delegate: "CPU"`**, режим **`VIDEO`**.

| Функция | Описание |
|---------|----------|
| **`getPoseLandmarker`** | `() => Promise<PoseLandmarker>` — ленивая singleton-инициализация: `FilesetResolver.forVisionTasks`, `PoseLandmarker.createFromOptions` (`numPoses: 1`). |
| **`getFaceDetector`** | `() => Promise<FaceDetector>` — singleton; `minDetectionConfidence: 0.5`. |
| **`extractPoseLandmarks`** | `(result: PoseLandmarkerResult) => NormalizedLandmark[] \| null` — первый набор `landmarks[0]` или `null`, если пусто. |
| **`extractFaceBoxNorm`** | `(result, vw, vh) => { left, top, right, bottom } \| null` — bounding box **первого** детекта в нормализованных координатах относительно изображения размера `vw`×`vh` (для кропа передаётся сторона квадрата). |

---

### `web/src/ml/squareFrame.ts`

| Функция | Описание |
|---------|----------|
| **`drawVideoCenterSquare`** | `(video, canvas) => number` — вычисляет сторону квадрата `min(videoWidth, videoHeight)`, копирует центральный квадрат из кадра видео в `canvas`, выставляет `canvas.width/height`. Возвращает сторону в пикселях или `0`, если нет контекста/размеров. Нужна для стабильного ввода в MediaPipe без предупреждений NORM_RECT на неквадратном видео. |

---

### `web/src/framing/types.ts`

| Имя | Смысл |
|-----|--------|
| **`FramingDetectorKind`** | `"pose" \| "face" \| "pose_hands"`. |
| **`PoseFramingProfile`** | `"full_body" \| "torso_sit" \| "feet_lower"`. |
| **`HandFramingMode`** | Режимы кистей для pose_hands. |
| **`FramingTestSpec`** | Полная спецификация пробы (см. таблицу JSON выше). |
| **`PlacementSignal`** | `"bad" \| "adjusting" \| "ok"` — грубое / среднее / хорошее кадрирование. |
| **`PlacementResult`** | `{ signal, confidence01, detailMessage }` — сигнал, число 0..1 для логики/отладки, текст для пользователя. |
| **`NormPoint`** | `{ x, y }` в нормализованных координатах. |

---

### `web/src/framing/geometry.ts`

Все координаты **нормализованы** в диапазоне, где кадр — квадрат 0..1 по x и y (кроп).

| Функция | Описание |
|---------|----------|
| **`inFrameWithMargin`** | `(nx, ny, margin) => boolean` — точка внутри прямоугольника \([margin, 1-margin]\) по обеим осям. |
| **`marginScore`** | `(nx, ny, margin) => number` — 0..1: насколько точка «в глубине» безопасной зоны; у края внутри margin даёт меньше 1. |
| **`clamp01`** | `(v) => number` — ограничение в \([0, 1]\). |
| **`faceRelativeArea`** | `(left, top, right, bottom) => number` — площадь прямоугольника лица как \|w\|·\|h\|. |
| **`faceCenter`** | Возвращает центр прямоугольника лица **`NormPoint`**. |
| **`faceCenteredEnough`** | `(c, maxOffset=0.22) => boolean` — центр лица близок к (0.5, 0.5). |
| **`singleDominantWrist`** | Проверяет, что видна одна доминирующая кисть: порог видимости 0.35, если обе — разница видимостей ≥ `minDelta`. |
| **`wristProminenceScore`** | `(w, likelihood, margin) => number` — комбинация `marginScore` по запястью и `likelihood`, через `clamp01`. |

---

### `web/src/framing/hysteresis.ts`

Класс **`PlacementHysteresis`**

| Член | Описание |
|------|----------|
| **Конструктор** | `(window = 10, requiredOk = 8)` — размер скользящего окна и число кадров «ОК» для стабильности. |
| **`push(ok: boolean)`** | Добавить результат кадра; при переполнении удаляет самый старый. |
| **`clear()`** | Очистить буфер (смена пробы, выключение камеры). |
| **`filled` (getter)** | Текущая длина буфера. |
| **`okCountInWindow` (getter)** | Сколько `true` в буфере. |
| **`isStableOk` (getter)** | `true`, если длина буфера равна `window` и `okCountInWindow >= requiredOk`. |

---

### `web/src/framing/rules.ts`

Константа **`PoseIdx`** — индексы точек BlazePose (нос, плечи, запястья, бёдра, колени, лодыжки).

Экспортируемые функции оценки:

| Функция | Описание |
|---------|----------|
| **`evaluatePose`** | `(spec, lms) => PlacementResult`. Если меньше 29 точек — «поза не обнаружена». Иначе по **`poseProfile`**: **`full_body`** — набор нос/плечи/бёдра/колени/лодыжки через внутренний **`scoreSet`**; **`torso_sit`** — плечи, бёдра, колени; **`feet_lower`** — **`scoreFeetLower`** (акцент на лодыжках в нижней части кадра). Пороги `minPoseLikelihood` и `margin` из `spec` с дефолтами в коде. Сигнал `ok` / `adjusting` / `bad` от порогов уверенности. |
| **`evaluatePoseHands`** | `(spec, lms) => PlacementResult`. Минимум 17 точек. Ветвление по **`handMode`**: **`either_wrist`** — достаточно одной заметной кисти; **`close_wrist`** — крупный план у центра; **`single_dominant_wrist`** — одна доминирующая рука + центрирование. |
| **`evaluateFace`** | `(spec, box) => PlacementResult`. Проверка площади лица между `minFaceRelativeSize` / `maxFaceRelativeSize`, вхождение углов bbox в зону с `margin`, центрирование. Смешанный **`confidence01`** из размера, центра и полей. |
| **`evaluatePlacement`** | `(spec, poseLms, faceBox) => PlacementResult` — диспетчер: `face` → `evaluateFace`, `pose_hands` → `evaluatePoseHands`, иначе `evaluatePose`. |

Внутренние вспомогательные функции (не экспорт, для чтения кода):

| Имя | Назначение |
|-----|------------|
| **`vis`** | Видимость landmark (по умолчанию 1). |
| **`norm`** | Landmark → `NormPoint`. |
| **`scoreSet`** | Оценка набора индексов: жёсткий отказ, если точка невидима или вне margin; иначе средний `marginScore * visibility`; `ok` при отсутствии hard fail и `conf >= 0.5`. |
| **`scoreFeetLower`** | Усреднение по коленям/лодыжкам, требование хотя бы одной лодыжки внизу кадра (`y >= 0.45`) внутри margin. |
| **`eitherWrist`**, **`closeWrist`**, **`singleDominant`** | Реализации режимов `pose_hands` с разными порогами `confidence01` и сообщениями. |

---

### `web/src/ui/poseCoordMap.ts`

| Функция | Описание |
|---------|----------|
| **`centerSquareNorm`** | `(vw, vh) => { x, y, w, h }` — в координатах **полного** кадра (viewBox 0..1) прямоугольник того же центрального квадрата, что и в `drawVideoCenterSquare`: при широком видео полосы по бокам, при высоком — сверху/снизу. |
| **`mapLandmarksSquareToFull`** | `(lms, vw, vh) => { x, y, visibility }[]` — линейное affine отображение каждой точки из координат кропа 0..1 в координаты полного кадра 0..1 с использованием **`centerSquareNorm`**. |

---

### `web/src/ui/poseSmoothing.ts`

Класс **`LandmarkSmoother`**

| Член | Описание |
|------|----------|
| **`alpha`** | Фиксировано `0.35` — вес **нового** кадра; сглаженная координата: `prev * 0.65 + current * 0.35`. |
| **`smooth(points)`** | Для каждого индекса поддерживает предыдущее значение в `Map`; первый кадр копирует точку; далее EMA по x и y. Возвращает новый массив точек. |
| **`reset()`** | Очищает историю (смена пробы, сброс pose, смена размера видео в оверлее). |

---

### `web/src/ui/frameGuideOverlay.ts`

Модуль реэкспортирует **`centerSquareNorm`** из `poseCoordMap`.

Класс **`FrameGuideOverlay`**

| Метод | Описание |
|-------|----------|
| **`constructor(spec)`** | Создаёт SVG с `viewBox="0 0 1 1"`, слоями `gZone` (подложка квадрата), `gSkel` (скелет), `gRest` (рамки, овал, текст, углы), фильтр свечения и градиент обводки. |
| **`element()`** | Возвращает корневой **`SVGSVGElement`** для вставки в DOM. |
| **`setSpec(spec)`** | Обновляет пробу; для `face` сбрасывает сглаживание и скелет; перерисовывает направляющие. |
| **`setSignal(s)`** | `PlacementSignal` — цвет рамок/скелета (ok / adjusting / bad). |
| **`setVideoSize(vw, vh)`** | Реальные пиксели видео для расчёта `centerSquareNorm` и пересчёта pose после resize (сброс smoother, **`rebuildPoseDisplayFromRaw`** при наличии `lastRawSquare`). |
| **`setPoseLandmarks(lms)`** | Для `face` или `null`/короткого массива — сброс. Иначе сохраняет сырьё в кропе, **`mapLandmarksSquareToFull`**, **`LandmarkSmoother.smooth`**, отрисовка **`POSE_CONNECTIONS`** и суставов с прозрачностью от visibility. |

Приватные методы (реализация):

| Имя | Назначение |
|-----|------------|
| **`rebuildPoseDisplayFromRaw`** | Пересчёт отображаемых точек после смены размера видео. |
| **`palette`**, **`clearSkeleton`**, **`drawSkeleton`** | Цвета по сигналу; очистка слоя скелета; линии по `PoseLandmarker.POSE_CONNECTIONS`, круги на суставах при `visibility >= 0.28`. |
| **`redrawGuides`** | Перерисовка зоны и подсказок по `detector` / `poseProfile` / `handMode`. |
| **`drawZonePlate`**, **`drawFaceGuide`**, **`drawHandsGuide`**, **`drawPoseGuide`** | SVG-формы подсказок (овал лица, прямоугольник кистей, full/torso/feet_lower). |
| **`label`**, **`drawCornerAccents`** | Текст по центру; декоративные углы на квадрате. |

Вспомогательная функция модуля:

| Имя | Описание |
|-----|----------|
| **`roundedRectPath`** | Строка `d` для SVG path — скруглённый прямоугольник. |

---

## Заметки по эксплуатации

- Модели и WASM грузятся с CDN; без сети первый запуск может не поднять ML.
- Инференс на **CPU**; сообщения про OpenGL в консоли WASM обычно не мешают.
- Для проб с кистями используются только **запястья** Pose (отдельной hand-модели в браузере нет).
- Анализ идёт по **центральному квадратному кропу**; для мимики лицо должно попадать в этот регион кадра.
