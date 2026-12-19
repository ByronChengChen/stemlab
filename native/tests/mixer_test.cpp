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
}
