"""Update the legacy feed only after verify-release.sh has checked the public APK."""
import json
from pathlib import Path
import subprocess
import sys

tag, code = sys.argv[1:]
subprocess.run(["tools/verify-release.sh", tag, code], check=True)
feed = Path("getUpdate")
data = json.loads(feed.read_text(encoding="utf-8"))
if int(code) <= data["versionCode"]:
    raise SystemExit("Версия уже объявлена или устарела")
data.update(versionCode=int(code), versionName=tag.removeprefix("v"),
            whatsNew=["Новая версия EX-S для Android TV и телефона"])
feed.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
