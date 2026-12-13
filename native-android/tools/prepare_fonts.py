#!/usr/bin/env python3
"""Prepare pinned, OFL-licensed website fonts as native Android resources."""
import hashlib, pathlib, sys, urllib.request, time
revision = "97b86ff6f36da243cc5de16185f9e82eebec2970"
root = pathlib.Path(sys.argv[1])
files = [
    ("ofl/instrumentserif/InstrumentSerif-Regular.ttf", "res/font/dct_instrument_serif.ttf", "36fac00ef9b7d523236df6536cb09c712bb2c7e4", 70012),
    ("ofl/inter/Inter%5Bopsz%2Cwght%5D.ttf", "res/font/dct_inter.ttf", "047c92f6e2212473dc436020afed689527076d44", 876576),
    ("ofl/instrumentserif/OFL.txt", "assets/licenses/InstrumentSerif-OFL.txt", "669ce7917bec662fcf7244d37f49c4277f6fbd73", 4405),
    ("ofl/inter/OFL.txt", "assets/licenses/Inter-OFL.txt", "21f6aff961064c2e429f570995e446bcdd555422", 4377),
]
def valid(data, digest, size):
    return len(data) == size and hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest() == digest
for path, destination, digest, size in files:
    target = root / destination
    if target.is_file() and valid(target.read_bytes(), digest, size):
        continue
    url = f"https://raw.githubusercontent.com/google/fonts/{revision}/{path}"
    for attempt in range(3):
        try:
            with urllib.request.urlopen(url, timeout=45) as response:
                data = response.read(size + 1)
            if not valid(data, digest, size):
                raise ValueError("Pinned font asset integrity mismatch")
            target.parent.mkdir(parents=True, exist_ok=True)
            temp = target.with_suffix(target.suffix + ".tmp")
            temp.write_bytes(data)
            temp.replace(target)
            break
        except (OSError, ValueError):
            if attempt == 2:
                raise
            time.sleep(4 * (attempt + 1))
    print("Verified " + destination)
