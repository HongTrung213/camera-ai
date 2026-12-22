"""Prepares app/src/main/assets/deblur.onnx.

Source: https://huggingface.co/opencv/deblurring_nafnet (NAFNet, MIT licence), file deblurring_nafnet_2025may.onnx.
Fixing the input to one tile size lets ONNX Runtime fold away thousands of shape operations.

    python tools/export_deblur.py deblurring_nafnet_2025may.onnx app/src/main/assets/deblur.onnx
"""
import sys
import tempfile

import onnx
import onnxruntime as ort

TILE = 512  # the network's pooling windows need at least 384 pixels

source, target = sys.argv[1:3]
model = onnx.load(source)
for value in [*model.graph.input, *model.graph.output]:
    for dim, size in zip(value.type.tensor_type.shape.dim, (1, 3, TILE, TILE)):
        dim.dim_value = size
with tempfile.NamedTemporaryFile(suffix=".onnx") as fixed:
    onnx.save(model, fixed.name)
    options = ort.SessionOptions()
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    options.optimized_model_filepath = target
    ort.InferenceSession(fixed.name, options, providers=["CPUExecutionProvider"])
