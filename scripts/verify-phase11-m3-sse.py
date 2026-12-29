"""Time real SSE on the isolated local acceptance store with the two-page seven-day fixture."""
import argparse
import concurrent.futures
import json
import os
import time
import urllib.error
import urllib.request
import uuid

BASE = 'http://127.0.0.1:8080/api'
QUESTIONS = {
    'local': 'What is the return condition for laptops?',
    'unsupported': 'What is the warranty fee for laptops?',
    'gemini': 'Does the return clock for laptops start at delivery and what if the box is opened?',
}


def post(path, payload, token=None):
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    request = urllib.request.Request(BASE + path, json.dumps(payload).encode(), headers)
    return urllib.request.urlopen(request, timeout=55)


def login(role):
    with post('/auth/login', {'email': role + '@m3.test',
                              'password': os.environ['M3_' + role.upper() + '_PASSWORD']}) as response:
        return json.load(response)['accessToken']


def conversation(token):
    with post('/chat/conversations', {}, token) as response:
        return '/chat/conversations/' + json.load(response)['id'] + '/messages'


def measure(token, path, group):
    payload = {'clientMessageId': str(uuid.uuid4()), 'language': 'en',
               'text': QUESTIONS['local' if group == 'concurrent' else group]}
    first, pages, text, status, event = None, [], '', 'unfinished', ''
    start = time.monotonic()

    def elapsed():
        return round((time.monotonic() - start) * 1000, 1)

    try:
        with post(path, payload, token) as response:
            for line in response:
                if line.startswith(b'event:'):
                    event = line[6:].decode().strip()
                if not line.startswith(b'data:'):
                    continue
                data = json.loads(line[5:])
                if event == 'delta' and data.get('text', '').strip():
                    if first is None:
                        first = elapsed()
                    text += data['text']
                elif event == 'citation':
                    pages.append(data['citation']['page'])
                elif event == 'done':
                    status = 'done'
                elif event == 'error':
                    status = data['error']['code']
    except urllib.error.HTTPError as error:
        status = str(error.code)
    return dict(group=group, first=first, complete=elapsed(), status=status, pages=pages,
                verified='unopened' in text and 'seven days' in text,
                abstained='could not verify this policy' in text)


def check(row):
    print(json.dumps(row), flush=True)
    if row['status'] != 'done' or row['first'] is None:
        raise SystemExit('Stream failed. Check admission limits and provider status before continuing.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('mode', choices=['local', 'gemini', 'concurrent'])
    parser.add_argument('count', type=int)
    parser.add_argument('--role', choices=['customer', 'staff', 'admin'], default='customer')
    args = parser.parse_args()
    if args.mode == 'concurrent':
        keys = [login(role) for role in ['customer', 'staff', 'admin']]
        with concurrent.futures.ThreadPoolExecutor(3) as pool:
            for _ in range(args.count):
                for row in pool.map(lambda k: measure(k, conversation(k), 'concurrent'), keys):
                    check(row)
    else:
        key = login(args.role)
        url = conversation(key)
        for _ in range(args.count):
            if args.mode == 'local':
                for label in ['local', 'unsupported']:
                    check(measure(key, url, label))
            else:
                check(measure(key, url, 'gemini'))
                time.sleep(5)
