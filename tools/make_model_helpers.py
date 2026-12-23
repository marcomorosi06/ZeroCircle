#!/usr/bin/env python3
"""Creates the small ONNX graphs that prepare images and simplify model outputs.

They contain no trained data. Running these steps in the native runtime is many times
faster than in Kotlin, above all in debug builds. Usage:

    pip install onnx==1.24.0
    python3 tools/make_model_helpers.py app/src/main/assets
"""
import pathlib
import sys

from onnx import TensorProto, checker, helper

OPSET = 18
IR_VERSION = 9


def value(name, kind, shape):
    return helper.make_tensor_value_info(name, kind, shape)


def constant(name, kind, values):
    return helper.make_tensor(name, kind, [len(values)], values)


def prepare():
    """Cuts an area out of RGBA pixels, then resizes and normalizes it as BGR planes."""
    nodes = [
        helper.make_node("Slice", ["pixels", "start", "end", "axes"], ["area"]),
        helper.make_node("Gather", ["area", "bgr"], ["colors"], axis=2),
        helper.make_node("Cast", ["colors"], ["numbers"], to=TensorProto.FLOAT),
        helper.make_node("Transpose", ["numbers"], ["planes"], perm=[2, 0, 1]),
        helper.make_node("Unsqueeze", ["planes", "first"], ["image"]),
        helper.make_node(
            "Resize", ["image", "", "", "size"], ["resized"],
            mode="linear", antialias=1, coordinate_transformation_mode="half_pixel"),
        helper.make_node("Sub", ["resized", "mean"], ["centered"]),
        helper.make_node("Div", ["centered", "deviation"], ["prepared"]),
    ]
    inputs = [
        value("pixels", TensorProto.UINT8, ["rows", "stride", 4]),
        value("start", TensorProto.INT64, [2]),
        value("end", TensorProto.INT64, [2]),
        value("size", TensorProto.INT64, [4]),
        value("mean", TensorProto.FLOAT, [1, 3, 1, 1]),
        value("deviation", TensorProto.FLOAT, [1, 3, 1, 1]),
    ]
    outputs = [value("prepared", TensorProto.FLOAT, [1, 3, "height", "width"])]
    constants = [
        constant("axes", TensorProto.INT64, [0, 1]),
        constant("bgr", TensorProto.INT64, [2, 1, 0]),
        constant("first", TensorProto.INT64, [0]),
    ]
    return helper.make_graph(nodes, "prepare", inputs, outputs, constants)


def shrink():
    """Halves the text map, so four times fewer points are left to group."""
    node = helper.make_node(
        "AveragePool", ["map"], ["small"], kernel_shape=[2, 2], strides=[2, 2])
    return helper.make_graph(
        [node], "shrink",
        [value("map", TensorProto.FLOAT, [1, 1, "height", "width"])],
        [value("small", TensorProto.FLOAT, [1, 1, "half_height", "half_width"])])


def best():
    """Keeps only the most likely character of each step, with its confidence."""
    node = helper.make_node("TopK", ["scores", "one"], ["confidence", "character"], axis=2)
    return helper.make_graph(
        [node], "best",
        [value("scores", TensorProto.FLOAT, [1, "steps", "classes"])],
        [value("confidence", TensorProto.FLOAT, [1, "steps", 1]),
         value("character", TensorProto.INT64, [1, "steps", 1])],
        [constant("one", TensorProto.INT64, [1])])


def choose():
    """Finds the most likely next token of a translation, which is never the padding."""
    nodes = [
        helper.make_node("Gather", ["logits", "last"], ["scores"], axis=1),
        helper.make_node("ScatterElements", ["scores", "padding", "never"], ["allowed"], axis=1),
        helper.make_node("ArgMax", ["allowed"], ["token"], axis=1, keepdims=0),
    ]
    return helper.make_graph(
        nodes, "choose",
        [value("logits", TensorProto.FLOAT, [1, "length", "tokens"]),
         value("padding", TensorProto.INT64, [1, 1])],
        [value("token", TensorProto.INT64, [1])],
        [helper.make_tensor("last", TensorProto.INT64, [], [-1]),
         helper.make_tensor("never", TensorProto.FLOAT, [1, 1], [float("-inf")])])


def main():
    folder = pathlib.Path(sys.argv[1])
    for build, name in (
            (prepare, "ocr"), (shrink, "ocr"), (best, "ocr"), (choose, "translate")):
        model = helper.make_model(
            build(), producer_name="ZeroCircle",
            opset_imports=[helper.make_opsetid("", OPSET)], ir_version=IR_VERSION)
        checker.check_model(model, full_check=True)
        target = folder / name / f"{build.__name__}.onnx"
        target.parent.mkdir(exist_ok=True)
        target.write_bytes(model.SerializeToString(deterministic=True))


if __name__ == "__main__":
    main()
