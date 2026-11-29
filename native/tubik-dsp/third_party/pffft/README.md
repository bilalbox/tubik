# PFFFT (Pretty Fast FFT)

Vendored from https://github.com/marton78/pffft (commit `5043ee219eb7dfdee48802f85abf6683a58bb511`),
originally written by Julien Pommier.

License: BSD-like (FFTPACKv5 / PFFFT), see `LICENSE` in this directory.

Files included (float-only real/complex transforms):
- `pffft.h`, `pffft_types.h`, `pffft_tuning.h`, `pffft_priv_impl.h`
- `pffft.c`, `pffft_common.c`
- `simd/` float SIMD backends (`pf_float.h`, `pf_sse1_float.h`, `pf_neon_float.h`, `pf_scalar_float.h`, etc.)
