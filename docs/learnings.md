# Learnings

> Check this section first when encountering errors. Add solutions here so the
> same problem is never debugged twice. Referenced by the `fix` workflow in
> AGENTS.md.

### Advertisement images render sideways/upside down in the live stream

**Context:** `infrastructure/overlay/LocalAdRenderer.kt` (image loading) and
`infrastructure/overlay/OpenGlOverlayAdapter.kt` (GL compositing) — the
in-stream advertisement banner overlay.

**Symptom:** Advertisement photos appear correctly oriented in the "Manage
Advertisements" picker screen, but the same image shows up rotated (or
mirrored) once composited into the live broadcast.

**Root cause:** `LocalAdRenderer.loadImage()` decoded ad photos with plain
`BitmapFactory` calls and never read the image's EXIF `Orientation` tag.
Phone camera/gallery photos are frequently stored as raw sensor pixel data
plus an EXIF rotation tag rather than physically rotated pixels. The
Manage Advertisements screen (`presentation/advertisements/AdvertisementsScreen.kt`)
displays thumbnails via Coil's `AsyncImage`, which applies EXIF rotation
automatically — masking the bug there. The GL overlay pipeline
(`OpenGlOverlayAdapter`) uploads the bitmap's raw pixels straight to a
texture with no rotation/flip step for the ad quad (unlike the camera/OES
pass, which has its own separate sensor-rotation matrix), so whatever
orientation the decoded bitmap was in is exactly what appears on stream.

**Solution:** Added `androidx.exifinterface` (`gradle/libs.versions.toml` +
`app/build.gradle.kts`). `LocalAdRenderer` now reads the image bytes once,
decodes them with `BitmapFactory.decodeByteArray`, reads the EXIF
`TAG_ORIENTATION` value, and applies the corresponding rotation/flip via a
`Matrix` before caching the bitmap. The EXIF-orientation → rotation/flip
mapping is a pure function (`exifTransformFor`, in the same file) with no
Android Bitmap/Matrix dependency, so it's unit-testable on the plain JVM —
see `LocalAdRendererExifTest.kt`.

**Prevention:** Any future code path that decodes user-supplied photos for
pixel-level use (GL textures, `Canvas` drawing, image processing) must apply
EXIF orientation explicitly — only UI-facing paths that go through Coil/Glide
get this for free.
