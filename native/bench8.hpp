#pragma once
#include <atomic>
#include <ctime>
#include <string>
#include <omp.h>
namespace bench8 {
inline std::atomic<long long> wall[3]{},cpu[2]{};
inline std::atomic<int> stage{0},team{0};
inline long long now(clockid_t id){timespec t{}; clock_gettime(id,&t);return t.tv_sec*1000000000LL+t.tv_nsec;}
// Slots alternate frequency/time for layers 0..4. Completed calls only.
inline std::atomic<long long> layerWall[10]{},layerCpu[10]{};
inline std::atomic<int> activeLayer{-1};
struct Layer {
 int index; long long begin, cpuBegin;
 explicit Layer(int i):index(i),begin(now(CLOCK_MONOTONIC)),cpuBegin(now(CLOCK_THREAD_CPUTIME_ID)){activeLayer=i;}
 ~Layer(){
  layerCpu[index]+=now(CLOCK_THREAD_CPUTIME_ID)-cpuBegin;
  layerWall[index]+=now(CLOCK_MONOTONIC)-begin;
  activeLayer=-1;
 }
};
inline void clear(){
 for(auto &v:layerWall)v=0;
 for(auto &v:layerCpu)v=0;
 activeLayer=-1;
 for(auto& x:wall)x=0;for(auto& x:cpu)x=0;team=0;stage=0;}
struct Scope {
 int op,prev; long long start;
 explicit Scope(int i):op(i),prev(stage.exchange(i+1)),start(now(CLOCK_MONOTONIC)){}
 ~Scope(){wall[op]+=now(CLOCK_MONOTONIC)-start;stage=prev;}
};
struct Worker {
 int slot=omp_get_thread_num(); long long start=now(CLOCK_THREAD_CPUTIME_ID);
 Worker(){if(omp_get_num_threads()==2)team=2;else if(!team.load())team=1;}
 ~Worker(){if(slot<2)cpu[slot]+=now(CLOCK_THREAD_CPUTIME_ID)-start;}
};
inline std::string summary(){
 auto ms=[](auto& v){return std::to_string(v.load()/1000000);};
 std::string detail="tf_active="+std::to_string(activeLayer.load())+" tf_ms=";
 for(int i=0;i<10;++i)detail+=(i?",":"")+ms(layerWall[i]);
 detail+=" tf_caller_cpu_ms=";
 for(int i=0;i<10;++i)detail+=(i?",":"")+ms(layerCpu[i]);
 return detail+" op="+std::to_string(stage.load())+" conv_ms="+ms(wall[0])+" deconv_ms="+ms(wall[1])+" transformer_ms="+ms(wall[2])+" team_peak="+std::to_string(team.load())+" region_cpu0_ms="+ms(cpu[0])+" region_cpu1_ms="+ms(cpu[1]);
}
}
