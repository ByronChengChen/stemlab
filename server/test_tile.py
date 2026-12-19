"""Emit an isolated test of the patched kernel; no model or engine build."""
from pathlib import Path
src = Path('engine/src/conv.hpp').read_text()
a = src.index('    const int rows = out_height * out_width;')
kernel = src[a:src.index('// Add bias', a)].rstrip()
assert src.count(kernel) == 2
print(r'''#include <Eigen/Core>
#include <omp.h>
#include <atomic>
#include <iostream>
#ifdef CHECK_SIMD
#if !defined(EIGEN_VECTORIZE_AVX2) || !defined(EIGEN_VECTORIZE_FMA)
#error Expected Eigen AVX2 and FMA
#endif
static_assert(Eigen::internal::packet_traits<float>::size == 8, "Expected 8 floats per packet");
#endif
int main() {
    std::atomic<unsigned> seen{0};
    for (int out_width : {1, 2047, 2048, 2049, 4096, 8201}) {
        seen.store(0);
        const int out_height=3, in_height=3, in_width=out_width/2+2;
        const int pad_height=1, pad_width=1, kernel_height=2, kernel_width=3;
        const int stride_height=1, stride_width=2, dilation_height=1, dilation_width=2;
        const int in_channels=5, out_channels=7;
        auto x = [&](int c,int h,int w) {
            seen.fetch_or(1u << omp_get_thread_num());
            return float((13*c+7*h+w)%19-9)/16;
        };
        Eigen::MatrixXf reshaped_weights = Eigen::MatrixXf::Random(out_channels,30);
''')
print(kernel)
print(r'''        unsigned mask=seen.load();
        for (int i=0;i<rows;i++) for (int o=0;o<out_channels;o++) {
            float expected=0;
            for(int k=0;k<30;k++) {
                int h=i/(out_width+2)+1-(k/3)%2, w=i%(out_width+2)+1-2*(k%3);
                if(h>=0 && h<in_height && w>=0 && w%2==0 && w/2<in_width)
                    expected+=x(k/6,h,w/2)*reshaped_weights(o,k);
            }
            if(!(std::abs(expected-result(i,o))<1e-5f)) return 1;
        }
        std::cout << out_width << ": OK, thread mask=" << mask << std::endl;
        if(out_width==8201 && mask!=(omp_get_max_threads()==2 ? 3u : 1u)) return 2;
    }
}''')