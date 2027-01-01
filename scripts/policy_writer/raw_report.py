"""Show the original record separately from a fresh diagnostic capture."""
from pathlib import Path
import html,json
root=Path(__file__).resolve().parents[3]/'bilingual/ai-practice'
out=root/'writer-reproduction'
h=['''<!doctype html><meta charset="utf-8"><title>Format investigation</title>
<style>body{max-width:960px;margin:3em auto;padding:0 3%;font:16px/1.7 system-ui;color:#16334b}pre{background:#edf4f6;padding:1em;white-space:pre-wrap;overflow-wrap:anywhere;font:inherit}h2{border-top:1px solid #bbd1d9}</style>
<h1>Ten prior format fallbacks</h1>
<p>The original run retained the fallback, a rejection flag, the finish reason and usage. It discarded the raw draft. No exact historical cause can be recovered. Below are new samples with the original prompt, model and parser. A refusal without its prefix and a leading introduction reproduced two rejection modes. The other eight were valid on replay. The new parser was checked offline on the same ten strings.</p>''']
for p in sorted((out/'all').glob('*.json')):
    r=json.loads(p.read_bytes())
    old=json.loads((root/'writer/all'/p.name).read_bytes())
    assert old['question']==r['question']
    first={k:v for e in old['trace'] for k,v in e.items()}
    new={k:v for e in r['trace'] for k,v in e.items()}
    assert first['invalidFormat'] and 'draft' not in first
    why='Did not reproduce. The original grammar accepted this new draft.'
    if new.get('invalidFormat'):
        why='The first line was a standalone refusal missing its ? prefix.' if len(new['draft'].splitlines())==1 else 'The initial introduction had no citation or ? marker. A single unrecognized header invalidated the entire draft.'
    h.append(f"""<h2>{r['id']} · {html.escape(r['question'])}</h2>
    <p>Historical finish — {first['finish']} · {first['usage']['output']} output tokens · raw text unavailable</p>
    <p><b>Replay</b> — {why}</p><pre>{html.escape(new['draft'])}</pre><a href="all/{p.name}">Captured trace</a>""")
(out/'raw.html').write_text(''.join(h))
