from pathlib import Path
import json,zipfile
for p in Path('.').rglob('*.java'):
 if 'build' in p.parts:continue
 try:p.read_text(encoding='utf-8')
 except UnicodeDecodeError:p.write_text(p.read_bytes().decode('cp1251'),encoding='utf-8');print('normalized',p)
values={
'en_us':{'once':'Allow once','remember':'Remember','deny':'Deny','consent':'Allow this source to receive the listed actions?','revoke':'Revoke trust','close':'Close','capture':'Press keys; Escape cancels, Delete unbinds.','search':'Search actions…','all_categories':'All categories','reset':'Reset binding','reset_all':'Reset all','hidden':'hidden','show':'Show action','hide':'Hide action','conflict':'Key is also used elsewhere','empty':'No available actions','waiting':'Press keys…','allow':'Manage trust','bind_help':'Assign a key or chord. Escape cancels, Delete unbinds.','subtitle':'Click a key to change it. F8 opens this menu.','settings':'Settings','simple':'Back to actions','controls':'CONTROLS','advanced_hint':'Permission, conflicts and reset controls.'},
'ru_ru':{'once':'Один раз','remember':'Запомнить','deny':'Отказать','consent':'Разрешить этому источнику получать указанные действия?','revoke':'Отозвать доверие','close':'Закрыть','capture':'Нажми клавиши; Escape — отмена, Delete — убрать бинд.','search':'Поиск действий…','all_categories':'Все категории','reset':'Сбросить назначение','reset_all':'Сбросить всё','hidden':'скрыто','show':'Показать действие','hide':'Скрыть действие','conflict':'Клавиша уже используется','empty':'Нет доступных действий','waiting':'Нажми клавиши…','allow':'Управление доверием','bind_help':'Назначь клавишу или сочетание. Escape — отмена, Delete — убрать.','subtitle':'Нажми на клавишу справа, чтобы изменить её. Меню — F8.','settings':'Настройки','simple':'К действиям','controls':'УПРАВЛЕНИЕ','advanced_hint':'Доверие серверу, конфликты и сброс назначений.'}}
for lang,v in values.items():Path('minecraft-common/src/main/resources/assets/expertbridge/lang/'+lang+'.json').write_text(json.dumps({'expertbridge.'+k:x for k,x in v.items()},ensure_ascii=False,indent=2),encoding='utf-8')
for jar in Path('forge/build/libs').glob('*-forge.jar'):
 with zipfile.ZipFile(jar) as z:print('forge assets',[(n,len(z.read(n))) for n in z.namelist() if '/lang/' in n]);print('mixin',z.read('expertbridge.mixins.json')[:100])
