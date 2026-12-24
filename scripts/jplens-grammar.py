"""Makes core's japanese/jplens-grammar.json from jplens's grammar rules (Apache-2.0):

    git clone https://github.com/charlie-1206/jplens
    git -C jplens checkout 3b5b394e94bad76eb4326751bd9f7db63bb1481e
    python scripts/jplens-grammar.py jplens/jplens/jlearn core/src/main/resources/de/niposch/yomitori/japanese/jplens-grammar.json

The rules' Python is read, not run.
"""
import ast,json,os,re,sys
src,out=sys.argv[1:3]
tree=ast.parse(open(src+'/grammar_rules.py',encoding='utf-8').read())
names={}
def ev(n):
    if isinstance(n,ast.Constant): return n.value
    if isinstance(n,(ast.List,ast.Tuple)): return [ev(x) for x in n.elts]
    if isinstance(n,ast.Name): return names[n.id]
    if isinstance(n,ast.JoinedStr): return ''.join(ev(v.value) if isinstance(v,ast.FormattedValue) else v.value for v in n.values)
    if isinstance(n,ast.BinOp) and isinstance(n.op,ast.Add): return ev(n.left)+ev(n.right)
    if isinstance(n,ast.ListComp):
        (g,),res=n.generators,[]
        assert not g.ifs
        for v in ev(g.iter): names[g.target.id]=v; res.append(ev(n.elt))
        return res
    raise ValueError(ast.dump(n))
rules=[]
for s in tree.body:
    if isinstance(s,ast.Assign):
        k=s.targets[0].id
        if k=='RULES':
            for c in s.value.elts:
                assert c.func.id=='R' and not c.keywords,ast.dump(c)[:200]
                rules.append([ev(a) for a in c.args])
        else: names[k]=ev(s.value)
L=lambda v:[v] if isinstance(v,str) else v
rules=[dict(id=i,name=p,level=l,seqs=L(s),examples=L(e)) for i,p,l,m,f,s,e in rules]
n=len(rules)
for l in open(src+'/grammar_rules_extra.jsonl',encoding='utf-8'):
    if l.strip():
        d=json.loads(l); rules.append(dict(id=d['id'],name=d['pattern'],level=d['level'],seqs=d['seqs'],examples=d['examples'],key=d['key']))
en=json.load(open(src+'/grammar_en.json',encoding='utf-8'))
for r in rules:
    e=en['rules'][r['id']]; r['meaning']=e['meaning'];r['formation']=e['formation']
    x=en['jlpt'].get(r.pop('key',''),{}).get('example')
    if x: r['example']=x
    if 'pattern' in e: r['name']=e['pattern']
for r in rules:
    # Not the readings and explanations some names have after them
    r['name']=re.sub('（(?:[ぁ-ゟ]+|[^（）]* / [^（）]*)）','',r['name'])
    assert r['id'] and r['name'] and r['meaning'] and r['seqs'] and r['examples'],r
assert len({r['id'] for r in rules})==len(rules)
# Examples jplens has no English for: Yomitori's own translations
own=dict(l.rstrip('\n').split('\t') for l in open(os.path.join(os.path.dirname(os.path.abspath(__file__)),'grammar-examples-en.txt'),encoding='utf-8'))
for r in rules:
    if 'example' not in r: r['example']=r['examples'][0]+'（'+own.pop(r['id'])+'）'
assert not own,own
# What Yomitori changes in them, as they were wrong on real sentences
def change(id,**new):
    r=next(r for r in rules if r['id']==id)
    for k,v in new.items(): r[k]=v
# ので isn't のだ, but のである is
change('noda',seqs=['の|ん:準体助詞 !で だ|です|でしょう','の|ん:準体助詞 で:助動詞 ある'])
# "Even though", not 応えるのに十分な ("to"), which only follows a verb's dictionary form
change('noni',seqs=[':助動詞|:形容詞 のに:接続助詞',':助動詞|:形容詞 の:準体助詞 に:格助詞'])
# Not 能力を持っている ("have")
change('wo_motte',seqs=['を もつ:動詞 て'])
# N1 and N2, two nouns, look like the JLPT's levels
change('jg5_002',name='〜は〜じゃありません／ではありません',meaning='A is not B (present negative of 「です」; 「じゃ」 is more colloquial, 「では」 is more formal)')
# The name had Chinese in it
change('jg5_093',name='〜が一番〜')
with open(out,'w',encoding='utf-8',newline='\n') as f:
    f.write('[\n'+',\n'.join(json.dumps(r,ensure_ascii=False) for r in rules)+'\n]\n')
print(len(rules),'rules')
