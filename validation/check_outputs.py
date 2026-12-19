"""Validate real upstream outputs; never fabricate missing stems."""
import hashlib
import json
from pathlib import Path
import sys
import numpy as np
import soundfile as sf

root = Path(sys.argv[1])
x, rate = sf.read(root / 'input.wav', always_2d=True)
names = ['drums', 'bass', 'other', 'vocals', 'guitar', 'piano']
files = sorted((root / 'stems').glob('*.wav'))
assert len(files) == 6, f'Expected six stems, found {len(files)}'
report = {'engine_revision': '4edae497a114de1ccb17ac9b4a2b8fc0144714d7',
          'sample_rate': rate, 'frames': len(x), 'stems': [],
          'precision': 'FP16 serialized upstream weights, FP32 Eigen inference; not FP32 weight parity',
          'quality_verified': False, 'android_verified': False}
for i, name in enumerate(names):
    p = root / 'stems' / f'target_{i}_{name}.wav'
    y, sr = sf.read(p, always_2d=True)
    assert sr == rate == 44100 and y.shape == x.shape and y.shape[1] == 2
    assert np.isfinite(y).all() and np.any(y != 0), name
    info = sf.info(p)
    assert info.subtype == 'FLOAT', info
    report['stems'].append({'name': name, 'sha256': hashlib.sha256(p.read_bytes()).hexdigest(),
                            'rms': float(np.sqrt(np.mean(y*y))), 'peak': float(np.max(np.abs(y)))})
(root / 'report.json').write_text(json.dumps(report, indent=2) + '\n')
print(json.dumps(report, indent=2))
