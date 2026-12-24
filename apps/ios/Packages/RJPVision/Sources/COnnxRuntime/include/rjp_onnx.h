#ifndef RJP_ONNX_H
#define RJP_ONNX_H

#include <stddef.h>
#include <stdint.h>

/// One model in memory.
typedef struct rjp_model rjp_model;

/// Numbers with their shape. In an input `values` belongs to the caller; in an output it is freed with `rjp_free`.
typedef struct {
    const char *_Nullable name;
    float *_Nullable values;
    size_t count;
    int64_t shape[8];
    size_t rank;
} rjp_tensor;

/// Each returns null when it went well, or else what went wrong, to be freed with `rjp_free`.
char *_Nullable rjp_model_open(const char *_Nonnull path, rjp_model *_Nullable *_Nonnull out);
char *_Nullable rjp_model_run(
    rjp_model *_Nonnull model, const rjp_tensor *_Nonnull inputs, size_t input_count, rjp_tensor *_Nonnull outputs, size_t output_count);
void rjp_model_close(rjp_model *_Nullable model);
void rjp_free(void *_Nullable pointer);

#endif
