from pathlib import Path
import xml.etree.ElementTree as ET
root=Path("app/src/main")
ns="{http://schemas.android.com/apk/res/android}"
def path_data(name):
    return ET.parse(root/"res"/"drawable"/name).find(".//path").get(ns+"pathData")
expected=path_data("lucide_profit.xml")
launcher="M3 16v5 M7.5 13v8 M12 16v5 M16.5 11v10 M21 10v11 M2 13L8 7l5 4 9-9 M16 2h6v6"
assert path_data("ic_stockday_foreground.xml")==path_data("ic_stockday_monochrome.xml")==launcher, "Launcher icons diverged"
assert ET.parse(root/"res"/"drawable"/"ic_stockday.xml").find(".//group/path").get(ns+"pathData")==launcher
assert expected=="M3 16v5 M7.5 13v8 M12 16v5 M16.5 11v10 M21 7v14 M2 13L8 7l5 4 9-9", "In-app profit icon must remain unchanged"
for version in (26,33):
    icon=ET.parse(root/"res"/f"mipmap-anydpi-v{version}"/"ic_stockday.xml").getroot()
    assert icon.tag=="adaptive-icon"
    assert icon.find("background").get(ns+"drawable")=="@color/stockday_launcher_background"
    assert icon.find("foreground").get(ns+"drawable")=="@drawable/ic_stockday_foreground"
    if version==33: assert icon.find("monochrome") is not None
app=ET.parse(root/"AndroidManifest.xml").find("application")
assert app.get(ns+"icon")==app.get(ns+"roundIcon")=="@mipmap/ic_stockday"
print("StockDay launcher and financial icon consistency checks passed")
