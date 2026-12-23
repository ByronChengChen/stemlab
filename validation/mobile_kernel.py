"""Use v6's existing row kernel on the pinned Android engine only."""
import hashlib, subprocess, sys, tempfile
from pathlib import Path
root = Path(__file__).resolve().parents[1]
engine = Path(sys.argv[1]).resolve()
conv = engine / 'src/conv.hpp'
if hashlib.sha256(conv.read_bytes()).hexdigest() != '28eaf9ffcc8c4b02a8bdf185267a10f5f5b2f9b5fc64be80b5ac79063191043f':
    sys.exit('unexpected convolution source')
with tempfile.TemporaryDirectory() as t:
    (Path(t)/'engine').symlink_to(engine, target_is_directory=True)
    for script in ['tile', 'test_tile']:
        subprocess.run([sys.executable, root/'server'/(script+'.py')], cwd=t, check=True)
# Insert probes after generating the independent v6 tile test.
import re
cross = engine / 'src/crosstransformer.cpp'
assert hashlib.sha256(cross.read_bytes()).hexdigest() == '0c2856d125179fbd6be4be50d87879a87ba4fab6ac68717f30509c48a63200be'
def instrument(path, groups):
    text = path.read_text()
    for pattern, kind, expected in groups:
        text,n = re.subn(pattern, lambda m:m.group()+'\n    bench8::Scope timing('+str(kind)+');',text)
        assert n == expected,(pattern,n)
    return '#include "bench8.hpp"\n'+text
text=instrument(conv,[(r'Eigen::Tensor3dXf conv2d(?:_fused_gelu)?\([^{}]+\{',0,2),
                      (r'Eigen::Tensor3dXf conv2d_tr\w*\([^{}]+\{',1,2)])
start=text.index('    for (int c = 0; c < in_channels; c++)')
end=text.index('    return output;',start)
text=text[:start]+"""    #pragma omp parallel num_threads(2) if(output.size() >= 262144 && in_channels > 1 && omp_get_max_threads()>1)
    {
    bench8::Worker sample;
    #pragma omp for schedule(static)
"""+text[start:end]+'    }\n'+text[end:]
assert text.count('constexpr int block = 2048;')==2
conv.write_text(text.replace('constexpr int block = 2048;', 'bench8::Worker sample; constexpr int block = 2048;'))
patched=instrument(cross,[(r'void demucscpp::apply_crosstransformer\([^{}]+\{',2,1)])
# Upstream alternates frequency and time; hash guard above pins the order.
slots = iter(range(10))
patched,n = re.subn(r'(?m)^    ((?:my|cross)_transformer_encoder_layer\(model, [^;]+;)$',
    lambda m: '    { bench8::Layer layer('+str(next(slots))+'); '+m[1]+' }',patched)
assert n == 10,n
cross.write_text(patched)
