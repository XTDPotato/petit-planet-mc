"""Verify the installed furniture resource layout in a production jar."""
from pathlib import Path
from zipfile import ZipFile
import sys, json

def verify(file):
    with ZipFile(file) as jar:
        files=set(jar.namelist())
        def read(name):
            return json.loads(jar.read(name))
        data=read('xbgd-furniture.json')
        cards=set(read('xbgd-idea-cards.json'))
        cards.discard('藤曼')
        cards.add('藤蔓')
        root='assets/xbgd/'
        catalog=data['designs']
        assert cards=={e['name'] for e in catalog if e['needs']}
        assert len({e['id'] for e in catalog})==len(catalog)
        seen=set()
        models=set()
        count=states_checked=0
        for d in catalog:
            ident=d['id']
            item=root+'models/item/'+ident+'.json'
            assert item in files,item
            while 'elements' not in (model:=read(item)):
                item=root+'models/'+model['parent'].split(':')[1]+'.json'
            raw=jar.read(item)
            assert raw not in seen,ident
            seen.add(raw)
            w,h=map(int,d['dim'].split('x'))
            footprint={(c['x'],c['y'] if d['mount']=='wall' else c['z']) for c in d['cells']}
            assert footprint=={(i,j) for i in range(w) for j in range(h)},ident
            for idx,c in enumerate(d['cells']):
                key=ident+('_part_'+str(idx) if idx else '')
                path=root+'models/block/furn/'+key+'.json'
                models.add(path)
                m=read(path)
                states=read(root+'blockstates/'+key+'.json')['variants']
                if c['bulb']:
                    assert d['lamp']
                    off_path=root+'models/block/furn/'+key+'_off.json'
                    models.add(off_path)
                    off=read(off_path)
                    assert off!=m and [p['from']+p['to'] for p in off['elements']]==c['boxes']
                    assert all(p.get('shade',True) for p in off['elements'])
                    for tex in off['textures'].values():
                        assert root+'textures/'+tex.split(':')[1]+'.png' in files,tex
                for r in range(4):
                    for lit in ([True,False] if d['lamp'] else [True]):
                        suffix=',lit='+str(lit).lower() if d['lamp'] else ''
                        state=states['turn='+str(r)+suffix]
                        variant=key+('_off' if c['bulb'] and not lit else '')
                        assert state['y']==(r+2)%4*90 and state['model']=='xbgd:block/furn/'+variant
                        states_checked+=1
                for tex in m['textures'].values():
                    assert root+'textures/'+tex.split(':')[1]+'.png' in files,tex
                assert [p['from']+p['to'] for p in m['elements']]==c['boxes']
                for j,p in enumerate(m['elements']):
                    a=p['from']
                    b=p['to']
                    assert all(isinstance(q,int) and 0<=q<=16 for q in a+b)
                    for prev in c['boxes'][:j]:
                        assert any(prev[k]>=b[k] or prev[k+3]<=a[k] for k in range(3)),key
                    for side,f in p['faces'].items():
                        u,v,s,t=f['uv']
                        i,k=(0,2) if side in ('up','down') else (2,1) if side in ('west','east') else (0,1)
                        assert 0<=u<s<=16 and 0<=v<t<=16 and (s-u,t-v)==(b[i]-a[i],b[k]-a[k]),key
                    count+=1
        assert models=={name for name in files if name.startswith(root+'models/block/furn/') and name.endswith('.json')}
        print(f'{len(catalog)} unique items, {len(cards)} recipes, {len(models)} block models, {states_checked} states, {count} boxes verified.')

if __name__=='__main__':
    verify(Path(sys.argv[1]))
