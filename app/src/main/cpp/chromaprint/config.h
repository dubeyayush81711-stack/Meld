/* Hand-written config for the Android build of Chromaprint 1.5.1 (LGPL-2.1+).
   Only the pieces Wavy needs: raw PCM in, fingerprint string out. No audio decoders. */
#ifndef WAVY_CHROMAPRINT_CONFIG_H_
#define WAVY_CHROMAPRINT_CONFIG_H_

#define HAVE_CONFIG_H 1
#define USE_KISSFFT 1
#define HAVE_STDINT_H 1
#define HAVE_STRING_H 1
#define HAVE_MEMORY_H 1
#define HAVE_INTTYPES_H 1

#define CHROMAPRINT_VERSION_MAJOR 1
#define CHROMAPRINT_VERSION_MINOR 5
#define CHROMAPRINT_VERSION_PATCH 1

#endif
