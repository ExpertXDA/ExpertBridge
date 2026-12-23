from pathlib import Path
p=Path('tools/prototype_test.py');s=p.read_text().replace("rglob('*.jar')","rglob('fabric-api-0.141.6+1.21.11.jar')").replace("hwnd=handles[0]","hwnd=handles[0];u.SetForegroundWindow(hwnd);time.sleep(.5)").replace("stderr=subprocess.STDOUT)\n wait(info.exists)","stderr=subprocess.STDOUT)\n wait(info.exists)");p.write_text(s)
