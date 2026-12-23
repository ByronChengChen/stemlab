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
