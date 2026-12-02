import json, pathlib, re, subprocess, sys, time, xml.etree.ElementTree as ET
pkg="dk.stockday.app"
out=pathlib.Path("android17-report")
out.mkdir(exist_ok=True)
def adb(*args):
    return subprocess.check_output(["adb",*args],timeout=60)
def seed():
    now=int(time.time()*1000)
    assets=[dict(symbol=f"PERF{i:03}",name=f"Synthetic company {i}",list="portfolio",shares=7,cost=10,currency="USD",widget=True) for i in range(270)]
    quotes=[dict(symbol=a["symbol"],name=a["name"],price=12+(i%13-6)/2,previous=12,currency="USD",time=now,fetched=now,history=[10,11,12]) for i,a in enumerate(assets)]
    prefs=ET.Element("map")
    for k,v in [("assets",json.dumps(assets)),("quotes",json.dumps(quotes)),("status","Benchmark")]:
        ET.SubElement(prefs,"string",name=k).text=v
    for k in ("auto","leaders","alerts"):
        ET.SubElement(prefs,"boolean",name=k,value="false")
    ET.SubElement(prefs,"long",name="updated",value=str(now))
    adb("shell","am","force-stop",pkg)
    adb("shell","pm","clear",pkg)
    adb("shell","run-as",pkg,"mkdir","-p","shared_prefs")
    subprocess.run(["adb","shell",f"run-as {pkg} sh -c 'cat > shared_prefs/stockday.xml'"],input=ET.tostring(prefs,encoding="utf-8",xml_declaration=True),check=True,timeout=30)
def measure(tag):
    seed()
    adb("logcat","-c")
    adb("shell","am","start","-W","-n",pkg+"/.MainActivity")
    time.sleep(3)
    adb("shell","uiautomator","dump","/sdcard/perf.xml")
    tree=ET.fromstring(adb("exec-out","cat","/sdcard/perf.xml"))
    assert any(n.attrib.get("text")=="270/270" for n in tree.iter("node")), "270 stocks not loaded"
    size=adb("shell","wm","size").decode()
    w,h=map(int,re.findall(r"(\d+)x(\d+)",size)[-1])
    def swipe(down):
        a,b=int(h*.83),int(h*.36)
        if not down:a,b=b,a
        adb("shell","input","swipe",str(w//2),str(a),str(w//2),str(b),"320")
    for i in range(4):swipe(i<2)
    time.sleep(1)
    adb("shell","dumpsys","gfxinfo",pkg,"reset")
    for i in range(24):
        swipe(i<12)
        time.sleep(.15)
    time.sleep(1)
    data=adb("shell","dumpsys","gfxinfo",pkg).decode()
    (out/f"scroll-{tag}-gfxinfo.txt").write_text(data)
    def metric(pattern):
        match=re.search(pattern,data)
        return float(match.group(1)) if match else None
    frames=metric(r"Total frames rendered:\s*(\d+)")
    jank=metric(r"Janky frames:\s*\d+\s*\(([\d.]+)%\)")
    result=dict(frames=frames,jank_percent=jank,p50_ms=metric(r"50th percentile:\s*(\d+)ms"),p95_ms=metric(r"95th percentile:\s*(\d+)ms"),p99_ms=metric(r"99th percentile:\s*(\d+)ms"))
    assert frames is not None and frames>=100 and jank is not None, result
    assert "Process: "+pkg not in adb("logcat","-d","-b","crash").decode()
    return result
# Compare against the previous published build on the same emulator. No user data.
candidate=sys.argv[1]
baseline=out/"baseline-0.2.7.apk"
subprocess.run(["gh","release","download","android-v0.2.7","--repo","rayzer-dk/StockDay","--pattern","StockDay_Android_v0.2.7.apk","--output",str(baseline),"--clobber"],check=True,timeout=90)
adb("uninstall",pkg)
adb("install",str(baseline))
before=measure("baseline")
adb("uninstall",pkg)
adb("install",candidate)
after=measure("candidate")
report=dict(baseline=before,candidate=after,jank_delta_pp=round(after["jank_percent"]-before["jank_percent"],2))
(out/"scroll-comparison.json").write_text(json.dumps(report,indent=2))
baseline.unlink()
print(json.dumps(report,indent=2))
