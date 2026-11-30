"""Offline dependency check for a NeoForge mods folder: reads every jar's (neoforge.)mods.toml, including
jar-in-jar nested mods, and compares each required/incompatible dependency's version range with what is
installed. Maven ranges only; versions compared numerically segment by segment, tags ignored."""
import sys, os, re, zipfile, io

def parse_toml_mods(text):
    """Return [(modId, version, [(depId, type, range)])] from a mods.toml, tolerant of formatting."""
    mods = []
    text = text.replace(chr(13) + chr(10), chr(10)).replace(chr(13), chr(10))  # a CRLF file hid its [[mods]] headers from the pattern below
    # split into [[mods]] blocks and [[dependencies.X]] blocks in order
    blocks = re.split(r'^[ \t]*(\[\[[^\]]+\]\])[ \t]*(?:#[^\n]*)?$', text, flags=re.M)
    cur_mod = None
    deps = {}
    order = []
    i = 1
    while i < len(blocks):
        head, body = re.sub(r'\s+', '', blocks[i]), blocks[i + 1]
        kv = dict((k, v.strip().strip('"')) for k, v in re.findall(r'^\s*([A-Za-z_]+)\s*=\s*("[^"]*"|[^\n#]+)', body, re.M))
        if head == "[[mods]]":
            mid = kv.get("modId", "")
            order.append((mid, kv.get("version", "")))
            deps.setdefault(mid, [])
        elif head.startswith("[[dependencies."):
            owner = head[len("[[dependencies."):-2].strip('"')
            deps.setdefault(owner, []).append((kv.get("modId", ""), kv.get("type", kv.get("mandatory", "required")), kv.get("versionRange", "")))
        i += 2
    for mid, ver in order:
        mods.append((mid, ver, deps.get(mid, [])))
    return mods

def read_jar(path_or_bytes, source):
    out = []
    z = zipfile.ZipFile(path_or_bytes)
    names = z.namelist()
    toml = "META-INF/neoforge.mods.toml" if "META-INF/neoforge.mods.toml" in names else ("META-INF/mods.toml" if "META-INF/mods.toml" in names else None)
    if toml:
        text = z.read(toml).decode("utf-8", "replace")
        manifest = z.read("META-INF/MANIFEST.MF").decode("utf-8", "replace") if "META-INF/MANIFEST.MF" in names else ""
        impl = re.search(r'Implementation-Version:\s*(\S+)', manifest)
        for mid, ver, deps in parse_toml_mods(text):
            if "${" in ver: ver = impl.group(1) if impl else "0"
            out.append((mid, ver, deps, source))
    for n in names:
        if n.startswith("META-INF/jarjar/") and n.endswith(".jar"):
            out += read_jar(io.BytesIO(z.read(n)), f"{source} > {os.path.basename(n)}")
    return out

def vkey(v):
    v = re.sub(r'^(1\.21\.1-|neoforge-|mc1\.21\.1-)', '', v)
    v = re.split(r'[-+]', v)[0]
    return [int(x) for x in re.findall(r'\d+', v)] or [0]

def cmp(a, b):
    ka, kb = vkey(a), vkey(b)
    n = max(len(ka), len(kb)); ka += [0] * (n - len(ka)); kb += [0] * (n - len(kb))
    return (ka > kb) - (ka < kb)

def in_range(ver, rng):
    rng = rng.strip()
    if not rng or rng == "*": return True
    if rng[0] not in "[(":
        return cmp(ver, rng) >= 0  # soft requirement "1.2" = at least
    lo_inc, hi_inc = rng[0] == "[", rng[-1] == "]"
    inner = rng[1:-1]
    if "," in inner:
        lo, hi = [x.strip() for x in inner.split(",", 1)]
    else:
        lo = hi = inner.strip()
    if lo:
        c = cmp(ver, lo)
        if c < 0 or (c == 0 and not lo_inc): return False
    if hi:
        c = cmp(ver, hi)
        if c > 0 or (c == 0 and not hi_inc): return False
    return True

def check(mods_dir):
    installed = {"minecraft": "1.21.1", "neoforge": "21.1.265"}
    entries = []
    for j in sorted(os.listdir(mods_dir)):
        if not j.endswith(".jar"): continue
        try: entries += read_jar(os.path.join(mods_dir, j), j)
        except Exception as e: print(f"  ! could not read {j}: {e}")
    for mid, ver, deps, src in entries:
        if mid: installed[mid] = ver
    problems = []
    for mid, ver, deps, src in entries:
        for did, dtype, rng in deps:
            dtype = dtype.lower()
            if did in ("minecraft", "neoforge"): continue
            if dtype in ("required", "true"):
                if did not in installed: problems.append(f"MISSING  {mid} ({src}) requires {did} {rng}")
                elif not in_range(installed[did], rng): problems.append(f"VERSION  {mid} ({src}) requires {did} {rng}, installed {installed[did]}")
            elif dtype == "incompatible" and did in installed and in_range(installed[did], rng):
                problems.append(f"CONFLICT {mid} ({src}) incompatible with {did} {rng}, installed {installed[did]}")
    return installed, problems

if __name__ == "__main__":
    for d in sys.argv[1:]:
        installed, problems = check(d)
        print(f"== {d}: {len(installed)} mod ids")
        for p in problems: print("  ", p)
        if not problems: print("   no dependency problems found")
