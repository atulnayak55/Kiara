# LiteRT-LM GPU Loading Issue

## Problem

Kiara was loading the Gemma 4 E4B LiteRT-LM model on CPU instead of GPU.

The app attempted:

```kotlin
EngineConfig(
    modelPath = file.absolutePath,
    backend = Backend.GPU(),
    maxNumTokens = 1024,
    cacheDir = context.cacheDir.absolutePath,
)
```

but `Engine.initialize()` failed with:

```text
Failed to create engine: INTERNAL:
third_party/odml/litert_lm/runtime/executor/llm_litert_compiled_model_executor.cc
```

Because GPU initialization failed, Kiara fell back to CPU, which made generation very slow.

## Root Cause

The APK included LiteRT-LM and the LiteRT CL/GL accelerator:

```text
libLiteRt.so
libLiteRtClGlAccelerator.so
liblitertlm_jni.so
```

However, Android was not exposing the OpenCL native libraries to the app process.

The logs showed:

```text
Failed to load OpenCL library with dlopen: library "libvndksupport.so" not found.
OpenCL not supported on this platform. Using OpenGL instead.
Failed to create litert::ml_drift::DelegateKernelLiteRt:
UNIMPLEMENTED: CreateSharedMemoryManager is not implemented.
```

So LiteRT could not use OpenCL, fell back to OpenGL, and then failed.

Our Gradle file also did not include the same GPU support dependency used by Google AI Edge Gallery.

## Fix

Added optional native library declarations to `AndroidManifest.xml`:

```xml
<uses-native-library
    android:name="libvndksupport.so"
    android:required="false" />
<uses-native-library
    android:name="libOpenCL.so"
    android:required="false" />
```

Added the Play Services TFLite GPU dependency to `app/build.gradle.kts`:

```kotlin
implementation("com.google.android.gms:play-services-tflite-gpu:16.4.0")
```

This matches the GPU dependency used by Google AI Edge Gallery.

## Verification

After rebuilding and reinstalling, the APK included:

```text
libLiteRt.so
libLiteRtClGlAccelerator.so
liblitertlm_jni.so
libtensorflowlite_jni_gms_client.so
```

The runtime logs changed from OpenGL fallback failure to successful OpenCL GPU loading:

```text
Loaded OpenCL library with dlopen.
Created OpenCL device from provided device id and platform id.
Replacing 2712 out of 2712 node(s) with delegate (LITERT_CL) node.
model.load.gpu: success
model.load_result: Model loaded.
Engine: loaded
```

GPU loading is now working.
