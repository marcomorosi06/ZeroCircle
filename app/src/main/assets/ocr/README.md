# OCR models

| File | Model | SHA-256 |
| --- | --- | --- |
| detector.onnx | PP-OCRv6 tiny detection | f42c0fbd294d95eac1a550e131b277dac97462c8025fa4b6c3cec1b7894bd3d5 |
| recognizer.onnx | PP-OCRv5 Latin mobile recognition | b20bd37c168a570f583afbc8cd7925603890efbcdc000a59e22c269d160b5f5a |

- Authors: PaddlePaddle, Apache License 2.0.
- Conversion to ONNX: RapidOCR, Apache License 2.0. The hashes match the model
  list published in its 3.10.1 release.
- characters.txt lists the characters of the recognizer, one per line.
- ModelIntegrityTest fails if a model changes.

## Helper graphs

prepare.onnx, shrink.onnx and best.onnx are part of ZeroCircle. They contain no
trained data: they resize images and simplify the outputs. They are created by
tools/make_model_helpers.py, which always gives the same files.
