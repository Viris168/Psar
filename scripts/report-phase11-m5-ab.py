"""Recalculate paired text inference costs and latency from the December synthetic benchmark."""
import csv
import sys
from phase11_usage import PRICES as prices
import json
import math
import statistics
from decimal import Decimal
from pathlib import Path

folder = Path(sys.argv[1]) if len(sys.argv)>1 else Path(__file__).resolve().parents[1] / 'task/evidence/m5-ab'
rows = {}
for filename in ['initial.jsonl','live.jsonl','recovery.jsonl','missing.jsonl','remaining.jsonl']:
    if not (folder/filename).exists():
        continue
    for line in (folder/filename).read_text().splitlines():
        row = json.loads(line)
        idx = (row['id'],row['arm'])
        if row.get('error') or not row.get('usage'):
            print('Excluded attempt',idx,row.get('error'),row.get('ms'))
            continue
        assert idx not in rows, idx
        usage = row['usage']
        if row['model'].startswith('deepseek-'):
            prompt = usage['prompt_tokens']
            cached = usage.get('prompt_cache_hit_tokens',0)
            output = usage['completion_tokens']
            total = usage['total_tokens']
        else:
            assert row['model'] == row['version']
            prompt = usage['promptTokenCount']
            cached = usage.get('cachedContentTokenCount',0)
            output = usage.get('candidatesTokenCount',0) + usage.get('thoughtsTokenCount',0)
            total = usage['totalTokenCount']
        assert 0 <= cached <= prompt and total == prompt + output, (idx, usage)
        pi,pc,po = map(Decimal,prices[row['model']])
        row.update(input=prompt,cached=cached,output=output,
                   usd=(pi*(prompt-cached)+pc*cached+po*output)/1000000)
        rows[idx] = row

if len({r['model'].split('-')[0] for r in rows.values()}) > 1:
    raise ValueError("Keep provider experiments in separate folders")
if any(r['model'].startswith('deepseek-') for r in rows.values()):
    print("DeepSeek peak-rate estimates. Off-peak charges may be lower.")
grades = {}
if (folder/'grades.csv').exists():
    with (folder/'grades.csv').open() as stream:
        for grade in csv.DictReader(stream):
            grades[int(grade['id']),grade['arm']] = grade
for idx,row in rows.items():
    grade=grades.get(idx,{})
    row.update(pass_score=grade.get('pass',''),review=grade.get('review',''))
fields = 'id arm lang model input cached output usd ms finish pass_score review prompt answer'.split()
with (folder/'results.csv').open('w') as out:
    writer = csv.DictWriter(out,fields,extrasaction='ignore',lineterminator='\n')
    writer.writeheader()
    writer.writerows(rows[idx] for idx in sorted(rows))

paired = [i for i in range(1,31) if all((i,a) in rows for a in 'AB')]
for i in paired:
    assert rows[i,'A']['prompt'] == rows[i,'B']['prompt']
for label,group in [('Overall',paired),('Changed',[i for i in paired if i<=8]),
                    ('Unchanged',[i for i in paired if i>8]),('English',[i for i in paired if i%2]),
                    ('Khmer',[i for i in paired if not i%2])]:
    if not group: continue
    costs = []
    for arm in 'AB':
        batch = [rows[i,arm] for i in group]
        times = sorted(r['ms'] for r in batch)
        totals = [sum(r[f] for r in batch) for f in ('input','cached','output','usd')]
        costs.append(totals[-1])
        print(label,arm,len(batch),'in cached out USD',*totals,'P50 P95 mean',
              statistics.median(times), times[math.ceil(.95*len(times))-1],
              round(statistics.mean(times),1),'correct',
              sum(int(r['pass_score']) for r in batch) if all(r['pass_score'] for r in batch) else 'pending')
    print('Savings %',round(100*(1-costs[1]/costs[0]),2))
if paired:
    base = sum(rows[i,'A']['usd'] for i in paired)
    fixed = sum(rows[i,'B' if i<=8 else 'A']['usd'] for i in paired)
    print("Holding baseline answers fixed for unchanged routes",fixed,
          "savings %",round(100*(1-fixed/base),2))
