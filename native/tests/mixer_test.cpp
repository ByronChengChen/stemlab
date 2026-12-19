#include "mixer.hpp"
#include <cassert>
#include <cmath>
#include <iostream>
int main() {
    stemlab::Mixer m;
    float original[2]={.9f,.8f};
    float sources[12]={.1f,.2f,.2f,.1f,.05f,.05f,0,0,0,0,0,0};
    float out[2];
    m.frame(sources,original,out);
    assert(std::abs(out[0]-.35f)<1e-6f);
    assert(std::abs(out[1]-.35f)<1e-6f);
    assert(m.position==1);
    std::cout << "PASS six-track shared-frame sum\n";
    m.set(0,0.0f,false,false);
    for(int i=0;i<256;i++) m.frame(sources,original,out);
    assert(std::abs(out[0]-.25f)<1e-5f);
    m.set(1,1.0f,false,true);
    for(int i=0;i<256;i++) m.frame(sources,original,out);
    assert(std::abs(out[0]-.2f)<1e-5f);
    m.original(true);
    for(int i=0;i<256;i++) m.frame(sources,original,out);
    assert(std::abs(out[0]-.9f)<1e-5f);
    m.seek(42);
    assert(m.position==42);
    std::cout << "PASS ramp mute solo original-AB seek\n";
}
