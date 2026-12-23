#include <jni.h>
#include <oboe/Oboe.h>
#include <atomic>
#include <thread>
#include <mutex>
#include "separation.hpp"
#include "mixer.hpp"
#include <omp.h>
#include "bench8.hpp"
namespace {
std::atomic<bool> cancelled{false},playing{false},stopping{false};
std::atomic<float> progressValue{0};
std::mutex lock;
stemlab::Mixer mixer;
std::thread worker;
std::shared_ptr<oboe::AudioStream> stream;
std::array<std::unique_ptr<stemlab::WavReader>,7> readers;
uint64_t frames=0;
std::string str(JNIEnv*e,jstring s){const char*p=e->GetStringUTFChars(s,nullptr);std::string r(p);e->ReleaseStringUTFChars(s,p);return r;}
void error(JNIEnv*e,const std::exception&x){e->ThrowNew(e->FindClass("java/lang/IllegalStateException"),x.what());}
void closePlayer(){stopping=true;playing=false;if(worker.joinable())worker.join();if(stream){stream->close();stream.reset();}for(auto&r:readers)r.reset();}
}
extern "C" {
JNIEXPORT void JNICALL Java_com_byron_stemlab_six_Native_separate(JNIEnv*e,jobject,jstring model,jstring input,jstring output){
 try{omp_set_dynamic(0);omp_set_max_active_levels(1);omp_set_num_threads(2);stemlab::separate(str(e,model),str(e,input),str(e,output),[](float p){progressValue=p;},[]{return cancelled.load();});}catch(const std::exception&x){error(e,x);}
}
JNIEXPORT jstring JNICALL Java_com_byron_stemlab_six_Native_metrics(JNIEnv* e,jobject){return e->NewStringUTF(bench8::summary().c_str());}
JNIEXPORT void JNICALL Java_com_byron_stemlab_six_Native_resetSplit(JNIEnv*,jobject){bench8::clear();cancelled=false;progressValue=0;}
JNIEXPORT void JNICALL Java_com_byron_stemlab_six_Native_cancel(JNIEnv*,jobject){cancelled=true;}
JNIEXPORT jfloat JNICALL Java_com_byron_stemlab_six_Native_progress(JNIEnv*,jobject){return progressValue;}
JNIEXPORT void JNICALL Java_com_byron_stemlab_six_Native_close(JNIEnv*,jobject){closePlayer();}
JNIEXPORT jlong JNICALL Java_com_byron_stemlab_six_Native_open(JNIEnv*e,jobject,jstring directory,jboolean hasOriginal){
 try{
  closePlayer();auto dir=str(e,directory);
  for(int s=0;s<6;s++)readers[s]=std::make_unique<stemlab::WavReader>(dir+"/target_"+std::to_string(s)+"_"+stemlab::names[s]+".wav");
  if(hasOriginal)readers[6]=std::make_unique<stemlab::WavReader>(dir+"/original.wav");
  frames=readers[0]->frames();
  for(auto&r:readers)if(r && r->frames()!=frames)throw std::runtime_error("Unequal stem lengths");
  oboe::AudioStreamBuilder b;b.setDirection(oboe::Direction::Output)->setFormat(oboe::AudioFormat::Float)->setChannelCount(2)->setSampleRate(44100)->setPerformanceMode(oboe::PerformanceMode::None)->setSharingMode(oboe::SharingMode::Shared);
  auto result=b.openStream(stream);if(result!=oboe::Result::OK)throw std::runtime_error(oboe::convertToText(result));
  if(stream->getSampleRate()!=44100)throw std::runtime_error("Audio device rejected 44100 Hz");
  {std::lock_guard<std::mutex>g(lock);mixer=stemlab::Mixer();}
  stopping=false;
  worker=std::thread([]{
   float data[7][1024]{},out[1024],one[12];bool started=false;
   while(!stopping){
    if(!playing){if(started){stream->requestPause();started=false;}std::this_thread::sleep_for(std::chrono::milliseconds(10));continue;}
    if(!started){if(stream->requestStart()!=oboe::Result::OK){playing=false;continue;}started=true;}
    size_t n=0;
    try{
     std::lock_guard<std::mutex>g(lock);auto pos=mixer.position;
     if(uint64_t(pos)>=frames){playing=false;continue;}
     n=std::min<uint64_t>(512,frames-pos);
     for(int s=0;s<7;s++)if(readers[s])readers[s]->read(pos,data[s],n);
     for(size_t i=0;i<n;i++){for(int s=0;s<6;s++)for(int c=0;c<2;c++)one[s*2+c]=data[s][i*2+c];mixer.frame(one,&data[6][i*2],&out[i*2]);}
    }catch(...){playing=false;continue;}
    size_t sent=0;while(sent<n&&!stopping){auto r=stream->write(out+sent*2,n-sent,100000000);if(!r||r.value()==0){playing=false;break;}sent+=r.value();}
   }
  });return frames;
 }catch(const std::exception&x){closePlayer();error(e,x);return 0;}
}
JNIEXPORT void JNICALL Java_com_byron_stemlab_six_Native_play(JNIEnv*,jobject,jboolean enabled){playing=enabled;}
JNIEXPORT void JNICALL Java_com_byron_stemlab_six_Native_control(JNIEnv*,jobject,jint i,jfloat gain,jboolean mute,jboolean solo){std::lock_guard<std::mutex>g(lock);mixer.set(i,gain,mute,solo);}
JNIEXPORT void JNICALL Java_com_byron_stemlab_six_Native_original(JNIEnv*,jobject,jboolean enabled){std::lock_guard<std::mutex>g(lock);mixer.original(enabled);}
JNIEXPORT void JNICALL Java_com_byron_stemlab_six_Native_seek(JNIEnv*,jobject,jlong frame){std::lock_guard<std::mutex>g(lock);mixer.seek(std::min<int64_t>(frame,frames));}
JNIEXPORT jlong JNICALL Java_com_byron_stemlab_six_Native_position(JNIEnv*,jobject){std::lock_guard<std::mutex>g(lock);return mixer.position;}
}
