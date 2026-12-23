from pathlib import Path
p=Path('tools/platform_test.py');s=p.read_text().replace("server=subprocess.Popen", "# Reset only the laboratory player's saved state; preserve it as evidence.\nplayerdata=LAB/'world/playerdata/7ea00a25-0710-3300-a626-0d40114f0e56.dat'\nif playerdata.exists():shutil.move(str(playerdata),str(playerdata.with_name(playerdata.name+'.lab-backup-'+str(time.time_ns()))))\nserver=subprocess.Popen")
p.write_text(s)
