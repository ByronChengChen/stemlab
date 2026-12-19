import json
from pathlib import Path
import numpy as np
import soundfile as sf
root=Path('evidence')
results=[]
for path in sorted((root/'stems').glob('*.wav')):
    a,sr=sf.read(path,always_2d=True)
    b,sr2=sf.read(root/'reference'/path.name,always_2d=True)
    assert a.shape==b.shape and sr==sr2
    error=float(np.sqrt(np.mean((a-b)**2)))
    relative=error/max(float(np.sqrt(np.mean(b*b))),1e-8)
    assert relative<0.002, (path.name,relative)
    results.append({'stem':path.name,'rmse':error,'relative_rmse':relative})
assert len(results)==6
(root/'parity.json').write_text(json.dumps(results,indent=2))
print(results)
