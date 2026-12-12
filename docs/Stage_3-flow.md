# Stage 3 – How the live preview works

Class: `stage3_preview/Stage3PreviewActivity.java`
Layout: `res/layout/activity_stage3_preview.xml`

> This document assumes the camera permission is **already granted**.
> In the code, `requestCameraIfNeeded()` sits between "surface ready" and
> "open camera"; with permission granted it goes straight to `openCamera()`.

---

## 1. The big picture

To show what the camera sees, five things must happen **in this order**.
Each arrow marked ⏳ means *"wait until Android calls us back"*.

```
TextureView created
   │ ⏳ wait for its surface
   ▼
Surface ready            (surfaceListener.onSurfaceTextureAvailable)
   │
   ▼
Open camera              (openCamera)
   │ ⏳ wait for the camera
   ▼
Camera opened            (cameraStateCallback.onOpened)
   │
   ▼
Create capture session   (createPreviewSession)
   │ ⏳ wait for the session
   ▼
Session ready            (sessionStateCallback.onConfigured)
   │
   ▼
Start repeating request  (startPreview)
   │
   ▼
Live image on screen
```

### TV analogy

| Code                        | TV analogy                                   |
|-----------------------------|----------------------------------------------|
| `TextureView`               | the TV screen                                |
| `SurfaceTexture`            | the screen's input socket                    |
| `surfaceListener`           | "the socket is installed, you can plug in"   |
| `openCamera`                | switching on the camera (the TV station)     |
| `createPreviewSession`      | plugging the cable into the socket           |
| `setRepeatingRequest`       | starting the broadcast: the picture appears  |

---

## 2. How the image travels

The camera never draws on the screen directly. It writes frames into a
`Surface`, and the TextureView shows whatever arrives there.

```
Camera ──→ previewSurface ──→ SurfaceTexture ──→ TextureView ──→ screen
           (Surface)          (TextureView's      (the view in
                               internal buffer)    the layout)
```

Every camera output needs its own `Surface`:
- now: `previewSurface` → the screen
- Stage 6: an `ImageReader` Surface → JPEG photo bytes

---

## 3. The objects involved

### Callback objects (declared as fields, called by Android)

| Field                   | Type                                      | Handed to Android in                          | Android calls                                 |
|-------------------------|-------------------------------------------|-----------------------------------------------|-----------------------------------------------|
| `surfaceListener`       | `TextureView.SurfaceTextureListener`      | `previewView.setSurfaceTextureListener(...)`  | `onSurfaceTextureAvailable` (+3 others)       |
| `cameraStateCallback`   | `CameraDevice.StateCallback`              | `manager.openCamera(...)`                     | `onOpened` / `onDisconnected` / `onError`     |
| `sessionStateCallback`  | `CameraCaptureSession.StateCallback`      | `new SessionConfiguration(...)`               | `onConfigured` / `onConfigureFailed`          |

We **declare** the methods and **hand over** the object.
We **never call** `onOpened`, `onConfigured` etc. ourselves – Android does.

### Data fields (filled step by step)

| Field             | Type                    | Filled by   | Filled in                              |
|-------------------|-------------------------|-------------|----------------------------------------|
| `previewView`     | `TextureView`           | us          | `onCreate` (`findViewById`)            |
| `cameraId`        | `String`                | us          | `onCreate` (`findBackCameraId()` → "0")|
| `cameraThread`    | `HandlerThread`         | us          | `onStart` (`startCameraThread()`)      |
| `cameraHandler`   | `Handler`               | us          | `onStart` (`startCameraThread()`)      |
| `cameraDevice`    | `CameraDevice`          | **Android** | `onOpened(camera)`                     |
| `previewSize`     | `Size`                  | us          | `createPreviewSession()`               |
| `previewSurface`  | `Surface`               | us          | `createPreviewSession()`               |
| `captureSession`  | `CameraCaptureSession`  | **Android** | `onConfigured(session)`                |

`cameraDevice != null` is our own way of knowing "the camera is open".
The callback only tells us when the state **changes**; it can't be asked.

---

## 4. Step by step

### Phase 1 – Screen is created

```
Menu: tap "Stage 3"
  └─ Intent → Android creates Stage3PreviewActivity

Fields are initialised (nothing visible happens):
  ├─ surfaceListener        prepared
  ├─ cameraStateCallback    prepared
  └─ sessionStateCallback   prepared

onCreate
  ├─ setContentView(...)                          builds the screen from XML
  ├─ previewView = findViewById(R.id.previewView) gets the TextureView
  ├─ previewView.setSurfaceTextureListener(...)   "tell me when the surface is ready"
  └─ cameraId = findBackCameraId()                "0"
```

At this point the TextureView exists, but its **surface does not exist yet**.
Android creates it a moment later, after the layout is drawn.
Calling `previewView.getSurfaceTexture()` now would return `null`.

### Phase 2 – Screen becomes visible

```
onStart
  ├─ startCameraThread()          "CameraThread" running, cameraHandler ready
  └─ previewView.isAvailable()?   first time: NO → do nothing, wait for the listener
```

### Phase 3 – Surface ready → open the camera

```
Android: surface is ready
  └─ surfaceListener.onSurfaceTextureAvailable(...)      [main thread]
       └─ (permission granted) → openCamera()
            └─ manager.openCamera(cameraId, cameraStateCallback, cameraHandler)
                 returns IMMEDIATELY, camera opens in the background
```

`openCamera` takes three arguments:

| Argument              | Question it answers                     |
|-----------------------|-----------------------------------------|
| `cameraId`            | **Which** camera? → "0"                 |
| `cameraStateCallback` | **Who** gets the result?                |
| `cameraHandler`       | **On which thread** is the result sent? |

### Phase 4 – Camera opened → create the session

```
Android: camera is open
  └─ cameraStateCallback.onOpened(camera)                [CameraThread]
       ├─ cameraDevice = camera
       └─ createPreviewSession()
```

What `createPreviewSession()` does:

```
previewSize = choosePreviewSize()               largest size ≤ 1920×1080, e.g. 1920×1080
texture = previewView.getSurfaceTexture()       the TextureView's buffer
texture.setDefaultBufferSize(w, h)              buffer matches the frame size
previewSurface = new Surface(texture)           the camera's "inbox"

config = new SessionConfiguration(
        SESSION_REGULAR,                         normal session
        [ OutputConfiguration(previewSurface) ], WHAT: all outputs
        cameraHandler::post,                     WHICH THREAD
        sessionStateCallback)                    WHO to tell

cameraDevice.createCaptureSession(config)       returns IMMEDIATELY
```

The session is the camera's **pipeline setup**: the camera must know all its
outputs in advance. In Stage 6 a second output (JPEG) is added to that list.

### Phase 5 – Session ready → start the frames

```
Android: session is ready
  └─ sessionStateCallback.onConfigured(session)          [CameraThread]
       ├─ captureSession = session
       └─ startPreview()
```

What `startPreview()` does:

```
builder = cameraDevice.createCaptureRequest(TEMPLATE_PREVIEW)
                                       an "order form" with preview defaults
                                       (includes continuous autofocus)
builder.addTarget(previewSurface)      send frames HERE
captureSession.setRepeatingRequest(builder.build(), null, cameraHandler)
                                       repeat this order for every frame (~30 fps)
```

→ **The live image appears on screen.**

Autofocus works because `TEMPLATE_PREVIEW` sets
`CONTROL_AF_MODE = CONTINUOUS_PICTURE`. The phone's camera system does the
focusing; our code doesn't. In Stage 4 we change this order form
(`CONTROL_AF_MODE_OFF` + `LENS_FOCUS_DISTANCE`) and send it again.

### Phase 6 – Leaving the screen (Back, Home, lock, app switch)

```
onStop
  ├─ closeCamera()
  │    ├─ captureSession.close()     stop the pipeline
  │    ├─ cameraDevice.close()       release the camera (green dot disappears)
  │    └─ previewSurface.release()   free the Surface memory
  └─ stopCameraThread()              quitSafely + join
```

Order matters: close the camera **before** stopping its thread.

### Phase 7 – Coming back to the screen

```
onStart
  ├─ startCameraThread()
  └─ previewView.isAvailable()?   YES – the surface still exists
       └─ (permission granted) → openCamera()   start the chain ourselves
```

Why: when coming back, the surface was never destroyed, so Android does
**not** call `onSurfaceTextureAvailable` again. Without this check the screen
would stay black.

| Situation               | Who starts the chain             |
|-------------------------|----------------------------------|
| First time on screen    | `surfaceListener` (surface new)  |
| Coming back to screen   | `onStart` (surface still exists) |

---

## 5. Which thread runs what

| Main thread                                  | CameraThread                    |
|----------------------------------------------|---------------------------------|
| `onCreate`, `onStart`, `onStop`              | `onOpened`                      |
| `onSurfaceTextureAvailable`                  | `onDisconnected`, `onError`     |
| `openCamera` (the call itself)               | `createPreviewSession`          |
| every `setText` (via `showText` → `runOnUiThread`) | `onConfigured`, `startPreview` |

Rules:
- Camera callbacks run on **CameraThread** because we pass `cameraHandler`
  (or `cameraHandler::post` as an Executor).
- Views may only be changed on the **main thread** → `showText()` uses
  `runOnUiThread(...)`.

---

## 6. Summary in four sentences

1. Wait for the screen area to be ready (`surfaceListener`).
2. Switch on the camera (`openCamera` → `onOpened`).
3. Connect the camera to the screen area (`createPreviewSession` → `onConfigured`).
4. Tell the camera to keep sending pictures (`setRepeatingRequest`).

Each step waits for Android to say "done" before the next one starts –
that is the only reason the code is split into so many callbacks.

---

## Known open item

The preview may look **stretched**: the camera sends 16:9 frames, but the
TextureView fills the whole (taller) screen. Fixed in a later step.