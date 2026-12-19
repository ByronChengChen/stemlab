#pragma once
#include <cstdint>
namespace stemlab {
class Mixer {
public:
    int64_t position=0;
    void frame(const float* sources,const float*,float* out) {
        out[0]=out[1]=0;
        for(int s=0;s<6;s++) for(int c=0;c<2;c++) out[c]+=sources[s*2+c];
        ++position;
    }
};
}
