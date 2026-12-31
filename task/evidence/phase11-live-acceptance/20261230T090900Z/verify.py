import json,urllib.request,urllib.error,os,subprocess,pathlib
P=pathlib.Path
w=P(os.environ['W'])
def get(path,i):
 try:
  r=urllib.request.urlopen(urllib.request.Request('http://127.0.0.1:45343/api/chat/conversations/'+path,headers={'Authorization':'Bearer '+(w/('jwt'+i)).read_text()}))
  return r.status,json.load(r)
 except urllib.error.HTTPError as e:return e.code,None
rows=subprocess.check_output(['bash',w/'db','-c',"select conversation_id,id from chat_messages where role='ASSISTANT'"],text=True)
ids=dict(x.split('|') for x in rows.splitlines())
docs={d['file']:d['pages'] for d in json.load(open('bilingual-questions.json'))['documents'] if d['audience']=='PUBLIC'}
print('id,page,owner_http,text_matches,other_http')
for f in sorted(P('turns').glob('*.json')):
 r=json.loads(f.read_text());c=r['conversation'];p=c+'/messages'
 print(f.stem,'history',get(p,'1')[0],'-',get(p,'2')[0],sep=',')
 for a in r['citations']:
  path=p+'/'+ids[c]+'/citations/'+str(a['chunkIndex'])+'?documentId='+a['documentId']
  s,v=get(path,'1')
  print(f.stem,a['title']+'#'+str(a['page']),s,bool(v and v['text']==docs[a['title']][a['page']-1] and v['source']==a),get(path,'2')[0],sep=',')
