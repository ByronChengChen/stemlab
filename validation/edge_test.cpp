#include "separation.hpp"
#include <cassert>
int main(){
    std::filesystem::create_directories("evidence/silence");
    {stemlab::WavWriter w("evidence/silent.wav");float z[64]{};w.append(z,32);w.finish();}
    stemlab::separate("not-loaded-for-silence","evidence/silent.wav","evidence/silence",[](float){},[]{return false;});
    for(int s=0;s<6;s++){
        stemlab::WavReader r("evidence/silence/target_"+std::to_string(s)+"_"+stemlab::names[s]+".wav");
        assert(r.frames()==32);float z[64];r.read(0,z,32);for(float v:z)assert(v==0);
    }
    bool cancelled=false;
    try{stemlab::separate("unused","evidence/silent.wav","evidence/cancelled",[](float){},[]{return true;});}
    catch(const std::runtime_error&e){cancelled=std::string(e.what())=="Cancelled";}
    assert(cancelled);
    std::cout<<"PASS silence finite zero output and cancellation before model loading\n";
}
