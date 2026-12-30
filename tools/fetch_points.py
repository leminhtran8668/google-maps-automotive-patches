#!/usr/bin/env python3
"""Tải trạm sạc ô tô và camera tốc độ ở Việt Nam từ OpenStreetMap -> points.csv"""
import json
import urllib.parse
import urllib.request

QUERY = """
[out:json][timeout:180];
area["ISO3166-1"="VN"][admin_level=2]->.vn;
(
  nwr["amenity"="charging_station"](area.vn);
  node["highway"="speed_camera"](area.vn);
);
out center tags;
"""


def usable_by_byd(tags):
    who = " ".join(tags.get(k, "") for k in ("operator", "brand", "network", "name")).lower()
    if any(x in who for x in ("vinfast", "v-green", "vgreen")):
        return False
    if tags.get("motorcar") == "no" or tags.get("access") in ("private", "no"):
        return False
    # Chỉ giữ trạm có ghi rõ cổng CCS2 hoặc Type 2
    return any(tags.get(k, "no") != "no" for k in ("socket:type2_combo", "socket:type2"))


def main():
    req = urllib.request.Request(
        "https://overpass-api.de/api/interpreter",
        data=urllib.parse.urlencode({"data": QUERY}).encode(),
        headers={"User-Agent": "drive-alert/0.1"},
    )
    with urllib.request.urlopen(req, timeout=200) as res:
        elements = json.load(res)["elements"]

    rows, count = [], {"cam": 0, "charger": 0}
    for e in elements:
        tags = e.get("tags", {})
        pos = e.get("center", e)
        if tags.get("highway") == "speed_camera":
            kind, name = "cam", "Camera tốc độ"
        elif usable_by_byd(tags):
            kind, name = "charger", tags.get("name") or tags.get("operator") or "Trạm sạc"
        else:
            continue
        name = " ".join(name.replace(",", " ").split())
        rows.append(f"{kind},{pos['lat']},{pos['lon']},,{name}")
        count[kind] += 1

    with open("points.csv", "w", encoding="utf-8") as f:
        f.write("\n".join(rows) + "\n")
    print(count)


if __name__ == "__main__":
    main()
