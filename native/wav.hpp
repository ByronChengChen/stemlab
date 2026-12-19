#pragma once
#include <algorithm>
#include <cstdint>
#include <fstream>
#include <stdexcept>
#include <string>
namespace stemlab {
inline void put16(std::ostream& s,uint16_t v){char b[2]={char(v),char(v>>8)};s.write(b,2);}
inline void put32(std::ostream& s,uint32_t v){char b[4]={char(v),char(v>>8),char(v>>16),char(v>>24)};s.write(b,4);}
inline uint32_t get32(std::istream& s){unsigned char b[4]{};s.read(reinterpret_cast<char*>(b),4);return b[0]|uint32_t(b[1])<<8|uint32_t(b[2])<<16|uint32_t(b[3])<<24;}
class WavWriter {
    std::fstream f;uint64_t count=0;bool done=false;
public:
    explicit WavWriter(const std::string& p):f(p,std::ios::binary|std::ios::out|std::ios::in|std::ios::trunc){
        if(!f)throw std::runtime_error("Cannot create WAV");
        f.write("RIFF",4);put32(f,0);f.write("WAVEfmt ",8);put32(f,16);put16(f,3);put16(f,2);
        put32(f,44100);put32(f,352800);put16(f,8);put16(f,32);f.write("data",4);put32(f,0);
    }
    void append(const float* x,size_t frames){
        if(done||count+frames>(UINT32_MAX-36)/8)throw std::runtime_error("WAV size limit");
        f.write(reinterpret_cast<const char*>(x),frames*8);count+=frames;
        if(!f)throw std::runtime_error("WAV write failed: disk full?");
    }
    void finish(){if(done)return;f.seekp(4);put32(f,36+count*8);f.seekp(40);put32(f,count*8);f.flush();if(!f)throw std::runtime_error("WAV finalize failed");done=true;}
};
class WavReader {
    std::ifstream f;uint64_t count=0;
public:
    explicit WavReader(const std::string& p):f(p,std::ios::binary){
        if(!f)throw std::runtime_error("Cannot open WAV");
        char header[44]{};f.read(header,44);
        if(std::string(header,4)!="RIFF"||std::string(header+8,8)!="WAVEfmt "||header[20]!=3||header[22]!=2||std::string(header+36,4)!="data")throw std::runtime_error("Expected canonical stereo float WAV");
        f.seekg(24);if(get32(f)!=44100)throw std::runtime_error("Expected 44100 Hz");
        f.seekg(40);count=get32(f)/8;
        f.seekg(0,std::ios::end);if(uint64_t(f.tellg())<44+count*8)throw std::runtime_error("Truncated WAV");
    }
    uint64_t frames()const{return count;}
    size_t read(uint64_t pos,float* out,size_t n){
        if(pos>=count)return 0;
        n=std::min<uint64_t>(n,count-pos);f.clear();f.seekg(44+pos*8);f.read(reinterpret_cast<char*>(out),n*8);
        if(!f)throw std::runtime_error("WAV read failed");
        return n;
    }
};
}
