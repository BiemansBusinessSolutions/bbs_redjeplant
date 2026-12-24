#include "rjp_onnx.h"

#include <stdlib.h>
#include <string.h>

#include "onnxruntime_c_api.h"

struct rjp_model {
    const OrtApi *api;
    OrtEnv *env;
    OrtSession *session;
};

static char *copy(const char *text) {
    size_t size = strlen(text) + 1;
    char *out = malloc(size);
    if (out) memcpy(out, text, size);
    return out;
}

static char *failed(const OrtApi *api, OrtStatus *status) {
    char *message = copy(api->GetErrorMessage(status));
    api->ReleaseStatus(status);
    return message;
}

#define TRY(call)                                 \
    do {                                          \
        OrtStatus *status = (call);               \
        if (status) {                             \
            error = failed(api, status);          \
            goto done;                            \
        }                                         \
    } while (0)

char *rjp_model_open(const char *path, rjp_model **out) {
    const OrtApi *api = OrtGetApiBase()->GetApi(ORT_API_VERSION);
    if (!api) return copy("another version of ONNX Runtime");
    char *error = NULL;
    OrtSessionOptions *options = NULL;
    rjp_model *model = calloc(1, sizeof *model);
    if (!model) return copy("no memory");
    model->api = api;
    TRY(api->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "rjp", &model->env));
    TRY(api->DisableTelemetryEvents(model->env));
    TRY(api->CreateSessionOptions(&options));
    TRY(api->CreateSession(model->env, path, options, &model->session));
done:
    if (options) api->ReleaseSessionOptions(options);
    if (error) {
        rjp_model_close(model);
    } else {
        *out = model;
    }
    return error;
}

char *rjp_model_run(rjp_model *model, const rjp_tensor *inputs, size_t input_count, rjp_tensor *outputs, size_t output_count) {
    const OrtApi *api = model->api;
    char *error = NULL;
    OrtMemoryInfo *memory = NULL;
    const char *input_names[8] = {0}, *output_names[8] = {0};
    OrtValue *input_values[8] = {0}, *output_values[8] = {0};
    if (input_count > 8 || output_count > 8) return copy("too many tensors");

    TRY(api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &memory));
    for (size_t i = 0; i < input_count; i++) {
        input_names[i] = inputs[i].name;
        TRY(api->CreateTensorWithDataAsOrtValue(memory, inputs[i].values, inputs[i].count * sizeof(float), inputs[i].shape, inputs[i].rank,
                                                ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &input_values[i]));
    }
    for (size_t i = 0; i < output_count; i++) {
        output_names[i] = outputs[i].name;
        outputs[i].values = NULL;
    }
    TRY(api->Run(model->session, NULL, input_names, (const OrtValue *const *)input_values, input_count, output_names, output_count, output_values));
    for (size_t i = 0; i < output_count; i++) {
        OrtTensorTypeAndShapeInfo *info = NULL;
        ONNXTensorElementDataType type = ONNX_TENSOR_ELEMENT_DATA_TYPE_UNDEFINED;
        float *values = NULL;
        TRY(api->GetTensorTypeAndShape(output_values[i], &info));
        OrtStatus *read = api->GetTensorElementType(info, &type);
        if (!read) read = api->GetDimensionsCount(info, &outputs[i].rank);
        if (!read && outputs[i].rank <= 8) read = api->GetDimensions(info, outputs[i].shape, outputs[i].rank);
        if (!read) read = api->GetTensorShapeElementCount(info, &outputs[i].count);
        api->ReleaseTensorTypeAndShapeInfo(info);
        TRY(read);
        if (type != ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT || outputs[i].rank > 8) {
            error = copy("unexpected output");
            goto done;
        }
        TRY(api->GetTensorMutableData(output_values[i], (void **)&values));
        outputs[i].values = malloc(outputs[i].count * sizeof(float));
        if (!outputs[i].values) {
            error = copy("no memory");
            goto done;
        }
        memcpy(outputs[i].values, values, outputs[i].count * sizeof(float));
    }
done:
    for (size_t i = 0; i < 8; i++) {
        if (input_values[i]) api->ReleaseValue(input_values[i]);
        if (output_values[i]) api->ReleaseValue(output_values[i]);
    }
    if (memory) api->ReleaseMemoryInfo(memory);
    if (error) {
        for (size_t i = 0; i < output_count; i++) {
            free(outputs[i].values);
            outputs[i].values = NULL;
        }
    }
    return error;
}

void rjp_model_close(rjp_model *model) {
    if (!model) return;
    if (model->session) model->api->ReleaseSession(model->session);
    if (model->env) model->api->ReleaseEnv(model->env);
    free(model);
}

void rjp_free(void *pointer) { free(pointer); }
