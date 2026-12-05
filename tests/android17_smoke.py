import json, time, subprocess, pathlib, xml.etree.ElementTree as ET, re

pkg = "dk.stockday.app"
out = pathlib.Path("android17-report")
out.mkdir(exist_ok=True)
def adb(*args, **kw):
    return subprocess.check_output(["adb", *args], **kw)
def record(name, *args):
    data = adb(*args)
    (out / name).write_bytes(data)
    return data.decode(errors="replace")
def dump():
    path = "/sdcard/stockday-ui.xml"
    for attempt in range(3):
        adb("shell", "rm", "-f", path)
        adb("shell", "uiautomator", "dump", path)
        try:
            root = ET.fromstring(adb("exec-out", "cat", path, stderr=subprocess.DEVNULL))
            if root.find("node") is not None:
                return root
        except (ET.ParseError, subprocess.CalledProcessError):
            pass
        time.sleep(0.35*(attempt+1))
    raise AssertionError("Android did not return a fresh accessibility tree")
def tap_desc(desc):
    root = dump()
    node = next(n for n in root.iter("node") if n.attrib.get("content-desc") == desc)
    x1,y1,x2,y2 = map(int,re.findall(r"\d+",node.attrib["bounds"]))
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    time.sleep(2)

now = int(time.time()*1000)
assets = [{"symbol":f"TEST{i:02}","name":f"Synthetic company {i}","list":"portfolio" if i<=7 else "watch","shares":1,"cost":10,"currency":"USD","widget":True} for i in range(1,87)]
quotes = [{"symbol":a["symbol"],"name":a["name"],"price":12,"previous":10,"currency":"USD","time":now,"fetched":now,"history":[10,11,10.5,12,11.8,12]} for a in assets]
prefs = ET.Element("map")
for k,v in [("assets",json.dumps(assets)),("quotes",json.dumps(quotes)),("status","Test data")]:
    ET.SubElement(prefs,"string",name=k).text=v
for k in ["auto","leaders","alerts"]:
    ET.SubElement(prefs,"boolean",name=k,value="false")
ET.SubElement(prefs,"long",name="updated",value=str(now))
adb("shell","run-as",pkg,"mkdir","-p","shared_prefs")
subprocess.run(["adb","shell",f"run-as {pkg} sh -c 'cat > shared_prefs/stockday.xml'"],input=ET.tostring(prefs,encoding="utf-8",xml_declaration=True),check=True)
# Seed a rising portfolio target and an unarmed watchlist target; lower is created below in the UI.
goal_fixture = ET.Element("map")
goal_data = {
    "TEST02":{"level":15,"baseline":12,"currency":"USD","setAt":now-1000},
    "TEST40":{"level":15,"baseline":None,"currency":"USD","setAt":now-1000},
}
ET.SubElement(goal_fixture,"string",name="targets").text = json.dumps(goal_data)
subprocess.run(["adb","shell",f"run-as {pkg} sh -c 'cat > shared_prefs/stockday_price_targets.xml'"],
    input=ET.tostring(goal_fixture,encoding="utf-8",xml_declaration=True),check=True)

adb("logcat","-c")
result = record("startup.txt","shell","am","start","-W","-n",pkg+"/.MainActivity")
assert "Status: ok" in result, result
time.sleep(3)
tree = dump()
assert any(n.attrib.get("text")=="TEST01" for n in tree.iter("node")), "Seeded portfolio not rendered"
assert any(n.attrib.get("content-desc")=="Тренд: рост" for n in tree.iter("node")), "Compact trend icon not rendered"
nodes=list(tree.iter("node"))
assert any(n.attrib.get("content-desc")=="Цель TEST02: выше, 15.00 USD" and n.attrib.get("class")=="android.widget.ImageView" for n in nodes), "Rising marker missing"
assert not any(n.attrib.get("content-desc","").startswith("Цель TEST01:") for n in nodes), "Untracked row has a marker"
brand=next(n for n in nodes if n.attrib.get("text")=="StockDay")
refresh=next(n for n in nodes if n.attrib.get("content-desc")=="Обновить котировки")
def height(n):
    bounds=list(map(int,re.findall(r"\d+",n.attrib["bounds"])))
    return bounds[3]-bounds[1]
assert height(brand)<=height(refresh), "Brand wraps on a narrow device"
assert any("цена покупки: 10.00 USD" in n.attrib.get("content-desc","") for n in nodes), "Purchase price missing"
assert not any("Пок." in n.attrib.get("text","") or "P/L" in n.attrib.get("text","") for n in nodes), "Old abbreviations still visible"
def right_edge(node):
    return int(re.findall(r"\d+",node.attrib["bounds"])[2])
price=next(n for n in nodes if n.attrib.get("text")=="12.00 USD")
pnl=next(n for n in nodes if n.attrib.get("content-desc")=="Прибыль/убыток: +2.00 USD")
change=next(n for n in nodes if n.attrib.get("text")=="+20.00%")
assert right_edge(price)==right_edge(pnl)==right_edge(change), "Price, percentage and P/L not aligned"
(out/"light.png").write_bytes(adb("exec-out","screencap","-p"))
tap_desc("Переключить тему")
(out/"dark.png").write_bytes(adb("exec-out","screencap","-p"))
tap_desc("Редактировать TEST01")
editor=dump()
buttons=[next(n for n in editor.iter("node") if n.attrib.get("text")==t and n.attrib.get("clickable")=="true") for t in ("Закрыть","Удалить","Сохранить")]
bounds=[list(map(int,re.findall(r"\d+",n.attrib["bounds"]))) for n in buttons]
assert len({(b[1],b[3]) for b in bounds})==1, "Editor actions not in one row"
assert all(bounds[i][2]<=bounds[i+1][0] for i in range(2)), "Editor buttons overlap"
assert any("видны только выбранные акции" in n.attrib.get("text","") for n in editor.iter("node")), "Widget selection hint missing"
(out/"editor.png").write_bytes(adb("exec-out","screencap","-p"))
# Verify persisted per-stock widget selection rather than only testing the filter function.
widget_switch=next(n for n in editor.iter("node") if n.attrib.get("text")=="Показывать в виджете" and n.attrib.get("checkable")=="true")
assert widget_switch.attrib.get("checked")=="true"
x1,y1,x2,y2=map(int,re.findall(r"\d+",widget_switch.attrib["bounds"]))
adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
time.sleep(.5)
x1,y1,x2,y2=bounds[2]
adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
time.sleep(2)
tap_desc("Редактировать TEST01")
editor=dump()
widget_switch=next(n for n in editor.iter("node") if n.attrib.get("text")=="Показывать в виджете" and n.attrib.get("checkable")=="true")
assert widget_switch.attrib.get("checked")=="false", "Widget selection not persisted"
buttons=[next(n for n in editor.iter("node") if n.attrib.get("text")==t and n.attrib.get("clickable")=="true") for t in ("Закрыть","Удалить","Сохранить")]
bounds=[list(map(int,re.findall(r"\d+",n.attrib["bounds"]))) for n in buttons]
x1,y1,x2,y2=bounds[0]
adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
time.sleep(2)
stock=next(n for n in dump().iter("node") if n.attrib.get("text")=="TEST01")
x1,y1,x2,y2=map(int,re.findall(r"\d+",stock.attrib["bounds"]))
adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
time.sleep(2)
chart=dump()
for period in ("День","Месяц","Квартал","Год","Всё время"):
    assert any(n.attrib.get("content-desc")=="Период: "+period for n in chart.iter("node")), "Missing chart range "+period
tap_desc("Период: День")
assert any(n.attrib.get("content-desc")=="Период: День" and n.attrib.get("selected")=="true" for n in dump().iter("node")), "Chart range not selected"
(out/"history-periods.png").write_bytes(adb("exec-out","screencap","-p"))
# User can persist an actual lower target from the stock sheet without live networking.
def tap_node(n):
    x1,y1,x2,y2 = map(int,re.findall(r"\d+",n.attrib["bounds"]))
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    time.sleep(1)
def by_text(t):
    return next((n for n in dump().iter("node") if n.attrib.get("text")==t and n.attrib.get("clickable")=="true"),None)
goal = by_text("Задать ценовую цель")
if goal is None:
    adb("shell","input","swipe","250","700","250","350","360")
    goal=by_text("Задать ценовую цель")
assert goal is not None, "Price-target action missing"
tap_node(goal)
(out/"target-new.png").write_bytes(adb("exec-out","screencap","-p"))
tap_node(next(n for n in dump().iter("node") if n.attrib.get("class")=="android.widget.EditText"))
adb("shell","input","text","11")
adb("shell","input","keyevent","4")
# Permission grant keeps the outcome screen stable, independent of OS permission-dialog copy.
if int(adb("shell","getprop","ro.build.version.sdk").strip()) >= 33:
    adb("shell","pm","grant",pkg,"android.permission.POST_NOTIFICATIONS")
tap_desc("Сохранить цель")
target_prefs=adb("exec-out","run-as",pkg,"cat","shared_prefs/stockday_price_targets.xml")
goal_doc={e.attrib["name"]:e.text for e in ET.fromstring(target_prefs)}
saved=json.loads(goal_doc["targets"])["TEST01"]
assert (saved["level"],saved["baseline"],saved["currency"])==(11,12,"USD"), saved
reopen=by_text("Цель: 11.00 USD")
assert reopen is not None, "Saved target could not be reopened"
tap_node(reopen)
target_editor=dump()
row=[]
for key,attr in [("Назад","text"),("Снять цель","content-desc"),("Сохранить цель","content-desc")]:
    row.append(next(n for n in target_editor.iter("node") if n.attrib.get(attr)==key and n.attrib.get("clickable")=="true"))
boxes=[list(map(int,re.findall(r"\d+",n.attrib["bounds"]))) for n in row]
assert len({(b[1],b[3]) for b in boxes})==1, "Target actions not in one row"
assert all(boxes[i][2]<=boxes[i+1][0] for i in range(2)), "Target actions not ordered or overlap"
(out/"target-editor.png").write_bytes(adb("exec-out","screencap","-p"))
tap_node(row[0])
tap_desc("Закрыть")
tap_desc("Уведомления")
assert any("TEST01" in n.attrib.get("text","") and "↓" in n.attrib.get("text","") for n in dump().iter("node")), "Saved lower target not listed"
(out/"price-targets.png").write_bytes(adb("exec-out","screencap","-p"))
tap_desc("Закрыть")
portfolio = list(dump().iter("node"))
assert any(n.attrib.get("content-desc")=="Цель TEST01: ниже, 11.00 USD" and n.attrib.get("class")=="android.widget.ImageView" for n in portfolio), "New lower marker did not refresh"
assert any(n.attrib.get("content-desc")=="Цель TEST02: выше, 15.00 USD" and n.attrib.get("class")=="android.widget.ImageView" for n in portfolio), "Rising marker disappeared"
assert not any(n.attrib.get("content-desc","").startswith("Цель TEST03:") for n in portfolio), "Plain row got the marker of another row"
target_node=next(n for n in portfolio if n.attrib.get("content-desc")=="Цель TEST01: ниже, 11.00 USD")
ticker_node=next(n for n in portfolio if n.attrib.get("text")=="TEST01")
price_node=next(n for n in portfolio if n.attrib.get("text")=="12.00 USD")
target_bounds=list(map(int,re.findall(r"\d+",target_node.attrib["bounds"])))
ticker_bounds=list(map(int,re.findall(r"\d+",ticker_node.attrib["bounds"])))
price_bounds=list(map(int,re.findall(r"\d+",price_node.attrib["bounds"])))
assert ticker_bounds[2] <= target_bounds[0] < target_bounds[2] <= price_bounds[0], "Goal must sit between ticker and quote"
(out/"target-markers.png").write_bytes(adb("exec-out","screencap","-p"))
tap_desc("Добавить акцию")
search=dump()
field=next(n for n in search.iter("node") if n.attrib.get("class")=="android.widget.EditText")
x1,y1,x2,y2=map(int,re.findall(r"\d+",field.attrib["bounds"]))
adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
adb("shell","input","text","TEST01")
time.sleep(2)
search=dump()
assert any(n.attrib.get("text")=="TEST01" for n in search.iter("node")), "Local search missing"
assert any(n.attrib.get("text")=="12.00 USD" for n in search.iter("node")), "Search cached price missing"
(out/"search.png").write_bytes(adb("exec-out","screencap","-p"))
adb("shell","input","keyevent","4")
time.sleep(1)
if any(n.attrib.get("text")=="Найти акцию" for n in dump().iter("node")): tap_desc("Закрыть")
tap_desc("Настройки")
(out/"settings.png").write_bytes(adb("exec-out","screencap","-p"))
adb("shell","input","keyevent","4")
time.sleep(1)
# Exercise both notification intent routes on a long list, including warm delivery.
for route,symbol,mode in [("price-move","TEST40","watch"),("price-target","TEST05","watch")]:
    result=adb("shell","am","start","-W","-f","0x04000000","-a","android.intent.action.VIEW",
        "-d",f"stockday://{route}/{symbol}","-n",pkg+"/.MainActivity","--es","mode",mode,"--es","symbol",symbol).decode()
    assert "Status: ok" in result or "Activity not started" in result, result
    tree=dump()
    assert any(n.attrib.get("content-desc")=="Из уведомления: "+symbol for n in tree.iter("node")), "Notification did not reveal "+symbol
    if route=="price-move":
        assert any(n.attrib.get("content-desc")=="Цель TEST40: направление ещё не определено, 15.00 USD"
            and n.attrib.get("class")=="android.widget.ImageView" for n in tree.iter("node")), "Unarmed watchlist marker missing"
    (out/f"{route}-highlight.png").write_bytes(adb("exec-out","screencap","-p"))
record("memory.txt","shell","dumpsys","meminfo",pkg)
record("graphics.txt","shell","dumpsys","gfxinfo",pkg)
adb("shell","input","keyevent","3")
time.sleep(2)
record("background-memory.txt","shell","dumpsys","meminfo",pkg)
logs=record("crashes.txt","logcat","-d","-b","crash")
assert "Process: "+pkg not in logs, logs
print("Android startup, synthetic portfolio, theme toggle, settings and background smoke checks passed")
