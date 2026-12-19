"""Patch only the pinned server build. Preserve upstream flattened row layout."""
from pathlib import Path
p = Path('engine/src/conv.hpp')
s = p.read_text()
start = s.index('    //  Apply an adapted im2col for transposed convolution')
head, body = s[:start], s[start:]
alloc = body[:body.index('    //  Reshape')]
gemm = 'Eigen::MatrixXf result = im2col_matrix * reshaped_weights.transpose();'
assert body.count(alloc) == body.count(gemm) == 2
body = body.replace(alloc, '').replace(gemm, """
    const int rows = out_height * out_width;
    const int expanded = out_width + 2 * pad_width;
    Eigen::MatrixXf result(rows, out_channels);
    // Share the former 4096-row scratch budget between two private tiles.
    const int team = rows > 2048 ? std::min(2, omp_get_max_threads()) : 1;
    #pragma omp parallel num_threads(team) if(team > 1)
    {
        constexpr int block = 2048;
        Eigen::MatrixXf tile(block, reshaped_weights.cols());
        #pragma omp for schedule(static)
        for (int base = 0; base < rows; base += block) {
            const int count = std::min(block, rows - base);
            tile.topRows(count).setZero();
            for (int kh=0; kh<kernel_height; ++kh)
            for (int kw=0; kw<kernel_width; ++kw) {
                for (int j=0; j<count; ++j) {
                    const int h=(base+j)/expanded + pad_height - kh*dilation_height;
                    const int v=(base+j)%expanded + pad_width - kw*dilation_width;
                    if (h<0 || v<0 || h%stride_height || v%stride_width ||
                        h/stride_height>=in_height || v/stride_width>=in_width) continue;
                    for (int c=0; c<in_channels; ++c)
                        tile(j,(c*kernel_height+kh)*kernel_width+kw)=x(c,h/stride_height,v/stride_width);
                }
            }
            result.middleRows(base,count).noalias() = tile.topRows(count) * reshaped_weights.transpose();
        }
    }
""")
p.write_text('#include <omp.h>\n' + head + body)