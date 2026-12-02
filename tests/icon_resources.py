from pathlib import Path
import xml.etree.ElementTree as ET
root=Path("app/src/main")
ns="{http://schemas.android.com/apk/res/android}"
def path_data(name):
    return ET.parse(root/"res"/"drawable"/name).find(".//path").get(ns+"pathData")
expected=path_data("lucide_profit.xml")
assert expected==path_data("ic_stockday_foreground.xml")==path_data("ic_stockday_monochrome.xml"), "Icons diverged"
for version in (26,33):
    icon=ET.parse(root/"res"/f"mipmap-anydpi-v{version}"/"ic_stockday.xml").getroot()
    assert icon.tag=="adaptive-icon"
    assert icon.find("background").get(ns+"drawable")=="@color/stockday_launcher_background"
    assert icon.find("foreground").get(ns+"drawable")=="@drawable/ic_stockday_foreground"
    if version==33: assert icon.find("monochrome") is not None
app=ET.parse(root/"AndroidManifest.xml").find("application")
assert app.get(ns+"icon")==app.get(ns+"roundIcon")=="@mipmap/ic_stockday"
print("StockDay launcher and financial icon consistency checks passed")
