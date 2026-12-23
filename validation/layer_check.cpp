#include "bench8.hpp"
#include <cassert>
#include <thread>
int main(){
 for(int i=0;i<10;i++){
  bench8::Layer probe(i); assert(bench8::activeLayer==i);
  std::this_thread::sleep_for(std::chrono::milliseconds(2));
 }
 assert(bench8::activeLayer==-1);
 for(auto &v:bench8::layerWall)assert(v>0);
 bench8::clear(); for(auto &v:bench8::layerWall)assert(v==0);
}
