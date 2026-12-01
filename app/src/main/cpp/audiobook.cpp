#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <algorithm>
#include <cmath>
#include <chrono>
#include <memory>
#include <stdexcept>
#include "zonos3.h"
#include "zac.h"
#include "ggml-cpu.h"
struct Narrator {
 zonos3_model model; zac_model decoder; std::atomic<bool> cancelled{false};
 ggml_threadpool_t pool=nullptr;
 ~Narrator() { zac_free(decoder); zonos3_model_free(model); if(pool) ggml_threadpool_free(pool); }
};
static void fail(JNIEnv *e, const char *s) { e->ThrowNew(e->FindClass("java/lang/IllegalStateException"), s); }
static std::string utf8(JNIEnv *e, jstring s) {
 // JNI modified UTF-8 corrupts non-BMP book text; get real UTF-8 through String.getBytes.
 auto cls=e->FindClass("java/lang/String"); auto id=e->GetMethodID(cls,"getBytes","(Ljava/lang/String;)[B");
 auto enc=e->NewStringUTF("UTF-8"); auto b=(jbyteArray)e->CallObjectMethod(s,id,enc);
 std::string result(e->GetArrayLength(b),'\0'); e->GetByteArrayRegion(b,0,result.size(),(jbyte*)result.data());
 e->DeleteLocalRef(b); e->DeleteLocalRef(enc); e->DeleteLocalRef(cls); return result;
}
extern "C" JNIEXPORT jlong JNICALL Java_dev_kalle_leaf_ZonosNative_create(JNIEnv*, jobject) { return (jlong)new Narrator; }
extern "C" JNIEXPORT void JNICALL Java_dev_kalle_leaf_ZonosNative_load(JNIEnv *e,jobject,jlong h,jint model,jint decoder) {
 try {
  auto *n=(Narrator*)h;
  if(!zonos3_model_load(n->model,("/proc/self/fd/"+std::to_string(model)).c_str(),false)) throw std::runtime_error("ZONOS3 model could not be loaded. Check that the selected bundle contains a compatible backbone GGUF.");
  if(n->cancelled) return;
  if(!zac_load(n->decoder,("/proc/self/fd/"+std::to_string(decoder)).c_str(),false)) throw std::runtime_error("ZONOS3 audio decoder could not be loaded. Check the bundle's matching ZAC decoder.");
  ggml_backend_cpu_set_n_threads(n->model.backend,4); ggml_backend_cpu_set_n_threads(n->decoder.backend,4);
  auto params=ggml_threadpool_params_default(4);
  n->pool=ggml_threadpool_new(&params);
  if(!n->pool) throw std::runtime_error("Could not allocate narration workers.");
  ggml_backend_cpu_set_threadpool(n->model.backend,n->pool); ggml_backend_cpu_set_threadpool(n->decoder.backend,n->pool);
  auto abort=[](void *p) { return ((Narrator*)p)->cancelled.load(); };
  ggml_backend_cpu_set_abort_callback(n->model.backend,abort,n); ggml_backend_cpu_set_abort_callback(n->decoder.backend,abort,n);
 } catch(const std::exception &x) { fail(e,x.what()); }
}
extern "C" JNIEXPORT void JNICALL Java_dev_kalle_leaf_ZonosNative_cancel(JNIEnv*,jobject,jlong h) { ((Narrator*)h)->cancelled=true; }
extern "C" JNIEXPORT void JNICALL Java_dev_kalle_leaf_ZonosNative_close(JNIEnv*,jobject,jlong h) { delete (Narrator*)h; }
extern "C" JNIEXPORT jfloatArray JNICALL Java_dev_kalle_leaf_ZonosNative_speak(JNIEnv *e,jobject,jlong h,jstring text,jfloatArray voice) {
 try {
  auto *n=(Narrator*)h; if(n->cancelled) return nullptr;
  std::vector<float> speaker(e->GetArrayLength(voice)); e->GetFloatArrayRegion(voice,0,speaker.size(),speaker.data());
  if(speaker.size()!=n->model.hp.speaker_dim) throw std::runtime_error("This voice embedding does not match the selected model.");
  zonos3_prompt_options options; options.speaker_embedding=speaker.data();
  zonos3_prompt prompt; std::string error;
  if(!zonos3_build_prompt(n->model,utf8(e,text),options,prompt,&error)) throw std::runtime_error(error);
  for(int attempt=0;attempt<2;attempt++) {
  auto began=std::chrono::steady_clock::now();
  std::vector<int32_t> generated; int eos=-1; zonos3_sampling sampling; sampling.seed=42+attempt;
  const int frames=zonos3_generate(n->model,prompt,450,sampling,1.0f,generated,eos,true,nullptr,
    [&](int frame,const int32_t*,int){
      if(frame==0) __android_log_print(ANDROID_LOG_INFO,"ReadwingAudio","PrefillMs=%lld",(long long)std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now()-began).count());
      return !n->cancelled.load(); });
  __android_log_print(ANDROID_LOG_INFO,"ReadwingAudio","Generated frames=%d eos=%d prefill=%d prompt=%d",frames,eos,prompt.prefill_frames,prompt.n_rows);
  if(n->cancelled) return nullptr;
  if(frames<1 || eos<0) throw std::runtime_error("ZONOS3 did not finish this passage. Try a different compatible model or voice.");
  auto generated_at=std::chrono::steady_clock::now();
  auto codes=zonos3_prefill_codes(n->model,prompt); codes.insert(codes.end(),generated.begin(),generated.end());
  int total=prompt.prefill_frames+frames;
  zac_stream stream; std::vector<float> audio;
  int end=std::min(eos>=0?eos:total,total-((int)n->model.hp.n_codebooks-1));
  // Use the CPU decoder's native batch width; every code/frame is still decoded.
  for(int f=0;f<end;f+=64) {
   if(n->cancelled) return nullptr;
   if(!zac_stream_decode(n->decoder,stream,codes.data(),total,std::min(f+64,end),audio)) throw std::runtime_error("The selected ZAC decoder could not decode this passage.");
  }
  if(!zac_stream_flush(n->decoder,stream,audio)) throw std::runtime_error("ZAC audio flush failed.");
  size_t drop=std::min(audio.size(),(size_t)prompt.prefill_frames*zac_samples_per_frame(n->decoder));
  float gain=zac_output_gain(n->decoder,-1.0); audio.erase(audio.begin(),audio.begin()+drop);
  for(float &v:audio) v*=gain; zonos3_soft_limit(audio.data(),audio.size());
  float peak=0; int invalid=0; for(float v:audio) { if(!std::isfinite(v)) invalid++; else peak=std::max(peak,std::abs(v)); }
  __android_log_print(ANDROID_LOG_INFO,"ReadwingAudio","Decoded samples=%zu peak=%g invalid=%d",audio.size(),peak,invalid);
  auto done=std::chrono::steady_clock::now();
  __android_log_print(ANDROID_LOG_INFO,"ReadwingAudio","Timing generationMs=%lld decodeMs=%lld",(long long)std::chrono::duration_cast<std::chrono::milliseconds>(generated_at-began).count(),(long long)std::chrono::duration_cast<std::chrono::milliseconds>(done-generated_at).count());
  if(!invalid && (audio.empty() || peak<.001f) && attempt==0) continue;
  if(audio.empty() || invalid || peak<.001f) throw std::runtime_error("ZONOS3 produced no usable speech for this passage. Try another voice or restart narration.");
  auto result=e->NewFloatArray(audio.size()); if(result) e->SetFloatArrayRegion(result,0,audio.size(),audio.data()); return result;
  }
  return nullptr;
 } catch(const std::exception &x) { fail(e,x.what()); return nullptr; }
}
