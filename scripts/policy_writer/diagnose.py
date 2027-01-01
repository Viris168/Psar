"""Reproduce the ten original rejections without changing generation or parser."""
from pathlib import Path
import subprocess, tempfile, shutil
HERE=Path(__file__).resolve().parent
with tempfile.TemporaryDirectory() as tmp:
    w=Path(tmp)
    for name in ['run.py','PolicyWriter.java']:
        text=subprocess.check_output(['git','show',f'e8dd636:scripts/policy_writer/{name}'],cwd=HERE,text=True)
        if name=='run.py':
            text=text.replace('ROOT=HERE.parents[1]',f"ROOT=Path({str(HERE.parents[1])!r})")
            text=text[:text.index('    plan=')]+'''    ids={r['id'][:3] for r in csv.DictReader((DATA/'writer/results.csv').open(encoding='utf-8-sig')) if r['arm']=='all' and r['invalid_format']=='True'}
    require(len(ids)==10,'original rejection count')
    plan=[('all',i,l,q) for i,l,q in prompts if i in ids]
    out=DATA/'writer-reproduction'
'''+text[text.index('    out.mkdir'):]
        else:
            text=text.replace('var answer=parse','write("draft",raw.toString());var answer=parse')
        (w/name).write_text(text)
    subprocess.run(['python3','-B',w/'run.py'],check=True)
