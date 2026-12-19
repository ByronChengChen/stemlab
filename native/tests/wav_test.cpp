#include "wav.hpp"
#include <cassert>
#include <filesystem>
#include <iostream>
int main() {
    const char* p="test-results/float.wav";
    {stemlab::WavWriter w(p); float x[]={.25f,-.5f,.75f,1.f};w.append(x,2);w.finish();}
    stemlab::WavReader r(p);
    assert(r.frames()==2);
    float x[4]={};assert(r.read(0,x,2)==2);assert(x[0]==.25f&&x[3]==1.f);
    assert(r.read(2,x,1)==0);
    std::cout<<"PASS IEEE float WAV roundtrip and bounded read\n";
}
