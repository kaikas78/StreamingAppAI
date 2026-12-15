# AI model for panorama auto-follow (optional)

Without a model here the app follows **motion** only, which already works.
To add people and ball detection:

1. On a computer with Python:
   ```
   pip install ultralytics
   yolo export model=yolo11n.pt format=tflite imgsz=640
   ```
   This creates `yolo11n_saved_model/yolo11n_float32.tflite`.
2. Copy it here as `detector.tflite`.
3. Optional: add `detector_labels.txt`, one class name per line in model order.
   Without it, a COCO model is assumed (0 = person, 32 = sports ball).

A COCO model finds players well but rarely sees a floorball (it is only a few
pixels wide in the panorama). Phase C of `specs/features/panorama-virtual-camera.md`
covers training a floorball model: classes `player` and `ball`, exported the same way.

Only float32-input models are supported (the default Ultralytics TFLite export).
