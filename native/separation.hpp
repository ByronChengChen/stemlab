#pragma once
#include "model.hpp"
#include "wav.hpp"
#include <filesystem>
#include <functional>
#include <memory>
#include <cmath>
namespace stemlab {
inline const char* names[6]={"drums","bass","other","vocals","guitar","piano"};
// Two-pass global normalization; bounded O(segment) overlap accumulator; shifts=0.
inline void separate(const std::string& modelPath,const std::string& input,const std::string& dir,
                     std::function<void(float)> progress,std::function<bool()> cancelled) {
    WavReader reader(input);const uint64_t total=reader.frames();
    if(total<2)throw std::runtime_error("Audio too short");
    auto check=[&]{if(cancelled())throw std::runtime_error("Cancelled");};
    std::filesystem::create_directories(dir);
    WavWriter original(dir+"/original.wav");
    std::vector<float> io(8192);double mean=0,m2=0;uint64_t seen=0;
    for(uint64_t p=0;p<total;p+=4096){check();auto n=reader.read(p,io.data(),4096);original.append(io.data(),n);
        for(size_t i=0;i<n;i++){double v=(double(io[2*i])+io[2*i+1])/2;
            if(!std::isfinite(v))throw std::runtime_error("Nonfinite audio");
            double d=v-mean;mean+=d/++seen;m2+=d*(v-mean);
        }
    }
    original.finish();const double sd=std::sqrt(m2/(seen-1));
    std::array<std::unique_ptr<WavWriter>,6> writers;
    for(int s=0;s<6;s++)writers[s]=std::make_unique<WavWriter>(dir+"/target_"+std::to_string(s)+"_"+names[s]+".wav");
    if(sd<1e-8){ // No undefined division: exact digital silence only.
        if(std::abs(mean)>1e-8)throw std::runtime_error("Degenerate DC input");
        std::fill(io.begin(),io.end(),0);
        for(uint64_t p=0;p<total;p+=4096){check();for(auto&w:writers)w->append(io.data(),std::min<uint64_t>(4096,total-p));}
    } else {
        auto model=std::make_unique<demucscpp::demucs_model>();
        if(!demucscpp::load_demucs_model(modelPath,model.get())||model->is_4sources)throw std::runtime_error("Six-source model required");
        const int length=343980,stride=257985;
        auto buffers=std::make_unique<demucscpp::demucs_segment_buffers>(2,length,6);
        auto stft=std::make_unique<demucscpp::stft_buffers>(buffers->padded_segment_samples);
        std::vector<float> chunk(length*2),acc(length*12,0),weights(length,0),output(stride*2);
        for(uint64_t offset=0;offset<total;offset+=stride){
            check();int n=reader.read(offset,chunk.data(),length),left=(length-n)/2;
            buffers->mix.setZero();
            for(int c=0;c<2;c++)for(int k=0;k<n;k++)buffers->mix(c,k+left)=(chunk[k*2+c]-mean)/sd;
            demucscpp::model_inference(*model,*buffers,*stft,[&](float p,const std::string&){check();progress(std::min(.99f,float(offset)/total+p*float(std::min<uint64_t>(stride,total-offset))/total));},0,1);
            for(int k=0;k<n;k++){
                float w=float(std::min(k+1,length-k))/(length/2);weights[k]+=w;
                for(int s=0;s<6;s++)for(int c=0;c<2;c++){
                    float value=buffers->targets_out(s,c,k+left);
                    if(!std::isfinite(value))throw std::runtime_error("Nonfinite model output");
                    acc[k*12+s*2+c]+=value*w;
                }
            }
            int emit=std::min<uint64_t>(stride,total-offset);
            for(int s=0;s<6;s++){
                for(int k=0;k<emit;k++)for(int c=0;c<2;c++)output[k*2+c]=acc[k*12+s*2+c]/weights[k]*sd+mean;
                writers[s]->append(output.data(),emit);
            }
            std::move(acc.begin()+emit*12,acc.end(),acc.begin());std::fill(acc.end()-emit*12,acc.end(),0);
            std::move(weights.begin()+emit,weights.end(),weights.begin());std::fill(weights.end()-emit,weights.end(),0);
        }
    }
    for(auto&w:writers)w->finish();progress(1);
}
}
