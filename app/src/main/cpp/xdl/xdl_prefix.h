// Added by Doppel, from the test of LSPlant: xdl_dsym for a symbol of which only the start of the name is known
#pragma once

#include "xdl.h"

#ifdef __cplusplus
extern "C" {
#endif

void *xdl_dsym_prefix(void *handle, const char *symbol, size_t *symbol_size);

#ifdef __cplusplus
}
#endif
