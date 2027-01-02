"""读取 Maven 根项目版本，避免误取父工程或依赖版本。"""
import re
import xml.etree.ElementTree as ET

version = ET.parse("pom.xml").getroot().findtext("{*}version", "").strip()
if not re.fullmatch(r"[0-9]+[.][0-9]+[.][0-9]+(?:-[0-9A-Za-z.-]+)?", version):
    raise SystemExit("项目版本格式无效")
print(version)
