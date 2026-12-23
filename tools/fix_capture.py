from pathlib import Path
p=Path('tools/prototype_test.py');s=p.read_text().replace("capture('prototype-04-capture','--click','290','160')","xy=290+(160<<16);u.PostMessageW(hwnd,512,0,xy);u.PostMessageW(hwnd,513,1,xy);u.PostMessageW(hwnd,514,0,xy);time.sleep(.3)")
p.write_text(s)
