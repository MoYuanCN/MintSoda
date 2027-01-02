"""验证可执行文件、内嵌 WebUI 和产物摘要；只在构建阶段生成清单。"""
import hashlib
import io
from pathlib import Path
import sys
import zipfile

folder = Path("dist")
jar, exe = folder / "MintSoda.jar", folder / "MintSoda.exe"
manifest = folder / "sha256.txt"
with exe.open("rb") as stream:
    if stream.read(2) != b"MZ":
        raise SystemExit("Windows 程序头无效")
with zipfile.ZipFile(jar) as archive:
    ui = [name for name in archive.namelist() if name.startswith("BOOT-INF/lib/mint-soda-ui-") and name.endswith(".jar")]
    if len(ui) != 1:
        raise SystemExit("JAR 中的前端模块缺失或重复")
    with zipfile.ZipFile(io.BytesIO(archive.read(ui[0]))) as web:
        if not web.read("META-INF/resources/index.html").strip():
            raise SystemExit("前端入口为空")

lines = []
for artifact in (jar, exe):
    size = artifact.stat().st_size
    with artifact.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    lines.append(f"{digest}  {artifact.name}\n")
    print(f"| {artifact.name} | {size} | `{digest}` |")

expected = "".join(lines).encode("ascii")
if sys.argv[1:] == ["--write"]:
    manifest.write_bytes(expected)
elif manifest.read_bytes() != expected:
    raise SystemExit("产物哈希或清单文件名不匹配")
