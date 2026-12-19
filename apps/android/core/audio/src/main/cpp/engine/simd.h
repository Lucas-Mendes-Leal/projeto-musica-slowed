// SlowCore Nativo · quatro números de uma vez, com as instruções do celular (NEON), do PC (SSE) ou sem
// nenhuma: as mesmas contas na mesma ordem, então o resultado é igual nos três. O compilador sozinho não
// faz isto nas somas em sequência (mudaria o arredondamento) nem nos números complexos.
#pragma once

#if defined(__aarch64__)
#include <arm_neon.h>
#elif defined(__SSE__) || defined(_M_X64)
#include <xmmintrin.h>
#endif

namespace slowcore::simd {

#if defined(__aarch64__)
using Four = float32x4_t;
inline Four zeros() { return vdupq_n_f32(0); }
inline Four load(const float *p) { return vld1q_f32(p); }
inline Four splat(float x) { return vdupq_n_f32(x); }
inline Four loadMirrored(const float *p) {
    const Four v = vrev64q_f32(vld1q_f32(p));
    return vextq_f32(v, v, 2);
}
inline Four add(Four a, Four b) { return vaddq_f32(a, b); }
inline Four sub(Four a, Four b) { return vsubq_f32(a, b); }
inline Four mul(Four a, Four b) { return vmulq_f32(a, b); }
inline void store(float *p, Four v) { vst1q_f32(p, v); }
/** p = {re0, im0, re1, im1, ...}: 4 números complexos separados em partes reais e imaginárias. */
inline void loadPairs(const float *p, Four &a, Four &b) {
    const float32x4x2_t v = vld2q_f32(p);
    a = v.val[0];
    b = v.val[1];
}
inline void storePairs(float *p, Four a, Four b) {
    const float32x4x2_t v = {{a, b}};
    vst2q_f32(p, v);
}
#elif defined(__SSE__) || defined(_M_X64)
using Four = __m128;
inline Four zeros() { return _mm_setzero_ps(); }
inline Four load(const float *p) { return _mm_loadu_ps(p); }
inline Four splat(float x) { return _mm_set1_ps(x); }
inline Four loadMirrored(const float *p) {
    const Four v = _mm_loadu_ps(p);
    return _mm_shuffle_ps(v, v, _MM_SHUFFLE(0, 1, 2, 3));
}
inline Four add(Four a, Four b) { return _mm_add_ps(a, b); }
inline Four sub(Four a, Four b) { return _mm_sub_ps(a, b); }
inline Four mul(Four a, Four b) { return _mm_mul_ps(a, b); }
inline void store(float *p, Four v) { _mm_storeu_ps(p, v); }
inline void loadPairs(const float *p, Four &a, Four &b) {
    const Four lo = _mm_loadu_ps(p), hi = _mm_loadu_ps(p + 4);
    a = _mm_shuffle_ps(lo, hi, _MM_SHUFFLE(2, 0, 2, 0));
    b = _mm_shuffle_ps(lo, hi, _MM_SHUFFLE(3, 1, 3, 1));
}
inline void storePairs(float *p, Four a, Four b) {
    _mm_storeu_ps(p, _mm_unpacklo_ps(a, b));
    _mm_storeu_ps(p + 4, _mm_unpackhi_ps(a, b));
}
#else
struct Four { float v[4]; };
inline Four zeros() { return {{0, 0, 0, 0}}; }
inline Four load(const float *p) { return {{p[0], p[1], p[2], p[3]}}; }
inline Four splat(float x) { return {{x, x, x, x}}; }
inline Four loadMirrored(const float *p) { return {{p[3], p[2], p[1], p[0]}}; }
inline Four add(Four a, Four b) { for (int i = 0; i < 4; ++i) a.v[i] += b.v[i]; return a; }
inline Four sub(Four a, Four b) { for (int i = 0; i < 4; ++i) a.v[i] -= b.v[i]; return a; }
inline Four mul(Four a, Four b) { for (int i = 0; i < 4; ++i) a.v[i] *= b.v[i]; return a; }
inline void store(float *p, Four v) { for (int i = 0; i < 4; ++i) p[i] = v.v[i]; }
inline void loadPairs(const float *p, Four &a, Four &b) {
    for (int i = 0; i < 4; ++i) { a.v[i] = p[2 * i]; b.v[i] = p[2 * i + 1]; }
}
inline void storePairs(float *p, Four a, Four b) {
    for (int i = 0; i < 4; ++i) { p[2 * i] = a.v[i]; p[2 * i + 1] = b.v[i]; }
}
#endif

}  // namespace slowcore::simd
