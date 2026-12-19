#pragma once
#include <algorithm>
#include <array>
#include <cstdint>
namespace stemlab {
// Owned by one audio thread. UI commands must be transferred at block boundaries.
class Mixer {
    std::array<float,6> gain{1,1,1,1,1,1}, current{1,1,1,1,1,1}, target{1,1,1,1,1,1};
    std::array<bool,6> mute{},solo{};
    float ab=0,abTarget=0;
    int remaining=0;
    void targets() {
        bool any=std::any_of(solo.begin(),solo.end(),[](bool b){return b;});
        for(int i=0;i<6;i++) target[i]=mute[i]||(any&&!solo[i])?0:gain[i];
        remaining=256;
    }
public:
    int64_t position=0;
    void set(int i,float g,bool m,bool s) {
        if(i<0||i>=6) return;
        gain[i]=std::clamp(g,0.f,2.f);mute[i]=m;solo[i]=s;targets();
    }
    void original(bool value) {abTarget=value?1.f:0.f;remaining=256;}
    void seek(int64_t p) {position=std::max<int64_t>(0,p);}
    void frame(const float* sources,const float* original,float* out) {
        if(remaining>0) {
            for(int i=0;i<6;i++) current[i]+=(target[i]-current[i])/remaining;
            ab+=(abTarget-ab)/remaining;--remaining;
        }
        for(int c=0;c<2;c++) {
            float sum=0;for(int s=0;s<6;s++) sum+=sources[s*2+c]*current[s];
            out[c]=std::clamp(sum*(1-ab)+original[c]*ab,-1.f,1.f);
        }
        ++position;
    }
};
}
