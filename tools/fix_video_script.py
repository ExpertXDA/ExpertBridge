from pathlib import Path
p=Path('tools/platform_test.py');s=p.read_text(encoding='utf-8').replace("video.stdin.write('q\n')",r"video.stdin.write('q\n')");p.write_text(s,encoding='utf-8')
