from pathlib import Path
p=Path('tools/proxy_network_test.py');s=p.read_text(encoding='utf-8').replace("time.sleep(3);u.PostMessageW(hwnd,257,75,0xc0000001)","console('two','bridgeexample grant BridgeLab');time.sleep(3);u.PostMessageW(hwnd,257,75,0xc0000001)");p.write_text(s,encoding='utf-8')
