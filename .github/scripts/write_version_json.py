import datetime
import json
import os
import subprocess

tag = os.environ["TAG_NAME"]
version_name = os.environ["VERSION_NAME"]
version_code = int(os.environ["VERSION_CODE"])
repo = os.environ["GITHUB_REPOSITORY"]
out_dir = os.path.join(os.environ["RUNNER_TEMP"], "release-apks")
notes = subprocess.check_output(["git", "log", "-1", "--pretty=%B"], text=True).strip()

assets = []
for name in ("PathTrace-arm64-v8a.apk", "PathTrace-armeabi-v7a.apk", "PathTrace-universal.apk"):
    path = os.path.join(out_dir, name)
    assets.append({
        "name": name,
        "sizeBytes": os.path.getsize(path),
        "browserDownloadUrl": f"https://github.com/{repo}/releases/download/{tag}/{name}",
        "apiAssetUrl": "",
    })

manifest = {
    "tagName": tag,
    "versionName": version_name,
    "versionCode": version_code,
    "releaseNotes": notes,
    "publishedAt": datetime.datetime.now(datetime.timezone.utc).isoformat().replace("+00:00", "Z"),
    "assets": assets,
}

out_path = os.path.join(out_dir, "version.json")
with open(out_path, "w", encoding="utf-8") as f:
    json.dump(manifest, f, indent=2)
print(f"Wrote {out_path}")
