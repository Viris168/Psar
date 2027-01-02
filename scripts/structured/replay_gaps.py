"""Replay only previously reviewed unresolved policy extractions. No provider access."""
import csv
import json
from pathlib import Path
import subprocess
import argparse

# Expected decision or missing detail, indexed by archived practice question.
EXPECTED = {
    '002-en': 'appointment', '029-km': 'សុពលភាព', '032-en': 'weekend',
    '034-en': 'fee', '036-en': 'closed', '038-en': 'individual',
    '042-en': 'company', '044-en': 'speaker', '045-km': 'វីដេអូ',
    '046-en': 'alone does not replace', '054-en': 'drop-off', '055-km': 'ថ្ងៃតែមួយ',
    '062-en': 'collection', '064-en': 'print', '074-en': 'matching',
    '079-km': 'កក់', '081-km': 'ជំនួស', '084-en': 'limit',
    '087-km': 'បែងចែក', '097-km': 'ម្ដងទៀត', '100-en': 'exchange location',
}


# Separate checks for the other four failure categories. Expected page(s),
# required phrase and an optional phrase which would indicate a wrong decision.
OTHER = {
    '001-km': ('lite.pdf#1','ចាប់ពីថ្ងៃទទួល','ថ្ងៃទី 1'),
    '003-km': ('amber.pdf#2','ឥឡូវនៅសល់ 1 ដង',''),
    '006-en': ('pro.pdf#4','replaced screen','within the time limit'),
    '009-km': ('fog.pdf#1','៩ ថ្ងៃធ្វើការ','នៅសល់ 0'),
    '018-en': ('lite.pdf#3','missing serial label','partially readable'),
    '020-en': ('amber.pdf#3','five business days','0 business day'),
    '023-km': ('pro.pdf#4','២៤ ថ្ងៃ','ថ្ងៃទី 24'),
    '024-en': ('lily.pdf#2','from purchase','do not confirm'),
    '033-km': ('pro.pdf#2','មិនគ្របដណ្តប់','មិនបានបញ្ជាក់'),
    '035-km': ('lite.pdf#1,pro.pdf#4','13 ថ្ងៃ','ថ្ងៃទី 11'),
    '037-km': ('amber.pdf#2','6 ដង','មិនបានបញ្ជាក់'),
    '058-en': ('fog.pdf#1','original debit card','do not confirm'),
    '060-en': ('amber.pdf#2','do not confirm a restart','remain now'),
    '076-en': ('lily.pdf#2','October 2026',''),
    '078-en': ('lite.pdf#1,pro.pdf#4','24 days','Day 24'),
    '086-en': ('fog.pdf#2','another unit',''),
    '092-en': ('amber.pdf#2','6 free','do not confirm'),
    '093-km': ('fog.pdf#1','នៅសល់ 2 ថ្ងៃ','នៅសល់ 0'),
    '095-km': ('lite.pdf#2','ការទទួលយករបស់ជំនួស','របៀបបង្ហាញ'),
    '097-km': ('pro.pdf#3','ម្ដងទៀត','របៀបបង្ហាញ'),
    '099-km': ('amber.pdf#2','រាប់ការជួសជុលដដែល','ឥឡូវនៅសល់'),
}


def main(build, archive, other):
    here = Path(__file__).resolve().parent
    rows = []
    with archive.open(encoding='utf-8-sig', newline='') as source:
        for r in csv.DictReader(source):
            if r['failure_type'] != 'Related rule without resolution':
                if other:
                    rows.append([r['id'], r['run'], r['question'], r['extraction'], *OTHER[r['id']]])
            elif not other:
                rows.append([r['id'], r['run'], r['question'], r['extraction'], EXPECTED[r['id']]])
    count, expected = (38, OTHER) if other else (37, EXPECTED)
    if len({(r[0], r[1]) for r in rows}) != count or len(rows) != count or {r[0] for r in rows} != expected.keys():
        raise ValueError('Unexpected set of reviewed practice turns')
    if (build/'classes/rules.tsv').read_bytes() != (here/'rules.tsv').read_bytes():
        raise ValueError('Policy table mismatch')
    cp = str(build/'classes') + ':' + (build/'cp').read_text().strip()
    subprocess.run(['javac', '-proc:none', '-cp', cp, '-d', build/'classes',
                    here/'PolicyWriter.java', here/'RuleChecks.java'], check=True)
    subprocess.run(['java', '-cp', cp, 'com.psar.ai.service.rag.RuleChecks', '--other' if other else '--gaps'],
                   input=json.dumps(rows).encode(), check=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('build', type=Path)
    parser.add_argument('archive', type=Path)
    parser.add_argument('--other', action='store_true')
    args = parser.parse_args()
    main(args.build, args.archive, args.other)
