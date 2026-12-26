# PFFFT (Pretty Fast FFT)

Vendored from https://github.com/marton78/pffft (commit `c136dfb36314058c8e2fcbca5cd5a113b083ea26`, version 1.4.0),
originally written by Julien Pommier.

License: BSD-like (FFTPACKv5 / PFFFT), see `LICENSE` in this directory.

Tubik builds the float library only (`pffft.c`, `pffft_eight.c`, `pffft_common.c`)
with runtime SIMD dispatch left off, matching the previous vendored layout's
single-variant compile. Headers live under `include/pffft/`.
