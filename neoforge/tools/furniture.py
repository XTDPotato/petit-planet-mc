"""Bake native blockstate and inventory models, split on 16px cell boundaries."""
from pathlib import Path
from collections import defaultdict, Counter
import re, json, sys, zlib, math

root = Path(__file__).resolve().parents[1]
out = Path(sys.argv[1])
src = root/'src/main/resources'
catalog = json.loads((root/'tools/furniture-source.json').read_text(encoding='utf8'))
art = 'assets/xbgd/'
written=set()
def emit(path, data):
    file=out/path
    file.parent.mkdir(exist_ok=True, parents=True)
    written.add(file)
    payload=json.dumps(data,separators=(',',':'),ensure_ascii=False).encode('utf8')
    if not file.exists() or file.read_bytes()!=payload:file.write_bytes(payload)

colors=dict(zip('白色 黄色 棕色 红色 绿色 青色 蓝色 橙色 粉色 紫色 灰色 银色 黑色 金色'.split(),
                'ivory honey brown red green mint blue orange rose purple gray silver black gold'.split()))
grains={'木制':'oak','藤草':'oak','竹制':'oak','金属':'iron','石制':'rock','布艺':'cloth',
        '毛线':'cloth','毛绒':'cloth','玻璃':'iron','冰雪':'iron','皮革':'cloth'}
stats=Counter()
def build(e):
    n,k=e['name'],e['kind'].split(',')[0]
    seed=zlib.crc32(n.encode())
    def has(rx): return bool(re.search(rx,n))
    width,depth=map(int,e['dim'].split('x'))
    wall=k in ('挂画','壁灯','壁挂装饰','窗户','挂帘','墙面') or has('挂钟|壁挂|壁式|挂毯|浴帘|油烟机|花洒|星航图')
    ceiling=k in ('吊灯','顶挂装饰','悬挂植物') or has('顶灯|吊扇')
    if k=='墙面':wall=False
    mount='wall' if wall else 'ceiling' if ceiling else 'bridge' if k=='桥梁' else 'floor'
    e['mount']=mount
    e['width'],e['depth']=width,1 if wall else depth
    e['lamp']=k in ('台灯','路灯','落地灯','壁灯','吊灯') or (k!='蜡烛' and has('灯'))
    e['light']=12 if e['lamp'] or k=='蜡烛' or has('篝火|壁炉') else 0
    if not e['material']:e['material']='石制' if has('石|砖|路|台阶') else '金属' if has('机|电|铁') else '木制'
    mats=e['material'].split(',')
    W,D=e['width']*16,e['depth']*16
    X,Z=W//2,D//2
    cs=[colors.get(c) for c in e['color'].split(',') if c in colors]
    if not cs:cs=[next((v for code,v in colors.items() if code[0] in n),['honey','brown','green','mint','blue','rose'][seed%6])]
    # Same colour family in the catalogue can include notably different finishes.
    finishes={
        '新生活深色矮柜':'dark','新生活浅色矮柜':'light','深木三角边柜':'dark','宝相花绘矮柜':'red',
        '沉香木六斗柜':'dark','红伞之森圆凳':'red','牧流云圆椅':'ice','菇木小圆凳':'brown',
        '胡桃木洗手台':'dark','蕉风藤织边几':'light','裁荷圆桌':'mint','果果乐风铃':'orange',
        '牧流云霞布帷幔':'rose','深绿街心栅栏':'leaf','街巷铁艺栏杆':'black','深木栅栏':'dark',
        '迎财纳福方凳':'red','同心合意方凳':'rose','童真玩偶凳':'honey','樱桃木星球盒':'red',
        '自然矮石栏':'light','裁荷地灯':'mint','复古补光灯':'black','不知寒梅鹤香炉':'ice',
        '缤纷气球组2号':'blue','苔绿石坡':'leaf','粉色棋格路':'rose','假日特调储藏桶':'honey',
        '事事如意':'orange','迎财纳福':'red','平安和顺':'mint','同心合意':'rose','前程锦绣':'blue'}
    if n in finishes:cs[0]=finishes[n]
    if has('陶羊偶|置景板'):cs[0]=finishes.get(n[:4],cs[0])
    grain=grains.get(mats[0],'plain')
    main=grain+'_'+cs[0]
    trim=grains.get(mats[-1],'plain')+'_'+(cs[1] if len(cs)>1 else 'light' if cs[0] in ('ivory','brown','black') else 'ivory')
    accent='plain_'+(cs[2] if len(cs)>2 else ['gold','mint','orange','rose','blue','green'][seed%6])
    wood='oak_light' if cs[0] in ('ivory','honey','rose') else 'oak_brown'
    if '金属' in mats and '木制' not in mats:wood='iron_gray'
    if '竹制' in mats:wood='oak_green'
    dark='oak_dark' if '木制' in mats else 'plain_black'
    pale='plain_ivory'
    metal='iron_gold'
    leaf='plain_leaf'
    parts=[]
    def box(m,x,y,z,w,h,d):
        if min(w,h,d)<=0:return
        assert all(isinstance(q,int) for q in (x,y,z,w,h,d))
        a,b,c=max(x,0),max(y,0),max(z,0)
        u,v,t=min(W,x+w),y+h,min(D,z+d)
        if u>a and v>b and t>c:parts.append([a,b,c,u,v,t,m])
    def slab(m,y,h,inset=0):box(m,inset,y,inset,W-2*inset,h,D-2*inset)
    def feet(m,h,edge=2,t=2):
        for x in [edge,W-edge-t]:
            for z in [edge,D-edge-t]:box(m,x,0,z,t,h,t)
    def disk(m,y,h,r=0,x=None,z=None):
        r=r or min(X,Z)
        if x==None:x=X
        if z==None:z=Z
        for f,s in [(r-2,r),(r,r-2)]:
            if f==r:continue
            box(m,x-f,y,z-s,2*f,h,2*s)
            box(m,x-s,y,z-f,2,h,2*f)
            box(m,x+f,y,z-f,2,h,2*f)
    def pot(x,y,z,size=4):
        box(main,x-size+1,y,z-size+1,2*size-2,5,2*size-2)
        box(trim,x-size,y+5,z-size,2*size,1,2*size)
        box('rock_brown',x-size+1,y+6,z-size+1,2*size-2,1,2*size-2)
        for j in range(3+seed%3):
            a=2*math.pi*j/5
            u=x+round(math.sin(a)*3); v=z+round(math.cos(a)*3)
            h=3+(seed>>(2*j))%5
            box(leaf,u,y+7,v,1,h,1)
            box('plain_green',u-2,y+6+h,v-1,4,1,3)
            if has('花|菊|兰|葵|百合|月季|朱顶红|盆景|草莓|芋'):
                petal='plain_'+next((c for cc,c in colors.items() if cc[0] in n),['red','rose','honey','ivory','purple'][seed%5])
                box(petal,u-1,y+7+h,v-1,3,2,3)
                box(metal,u,y+9+h,v,1,1,1)
    def sign(x,y,z,w,h):
        box(wood,x,y,z,w,h,2)
        box(main,x+1,y+1,z+2,w-2,h-2,1)
        for i in range(2,w-2,2):
            bits=seed>>((i*3)%26)
            box(trim,x+i,y+2+bits%max(1,h-5),z+3,1,2,1)
    def lantern(x,y,z):
        box(wood,x-4,y,z-4,8,1,8)
        box('*plain_gold',x-3,y+1,z-3,6,6,6)
        for dx in [-4,3]:
            for dz in [-4,3]:box(main,x+dx,y+1,z+dz,1,6,1)
        box(main,x-5,y+7,z-5,10,1,10)
        box(trim,x-3,y+8,z-3,6,1,6)
    def pattern(x,y,z,w,h):
        for j in range(4):
            u=(seed>>(j*4))%max(1,w-3)
            box([trim,pale,accent,metal][j],x+u,y+(seed>>(j*3))%max(1,h-3),z,2+seed%2,2,1)
    def category(c):
        e['style']=c
        stats[c]+=1

    if e['id'] in ('maize_table','maize_chair','maize_stool','maize_cabinet','harvest_table','harvest_chair','bamboo_table','maize_lamp','maize_plant','sunny_stool'):
        category('classic')
        raw=json.loads((src/art/'models/item'/(e['id']+'.json')).read_text())
        for part in raw['elements']:
            parts.append(part['from']+part['to']+['@'+part['faces']['up']['texture'][1:]])
    elif k in ('地板','道路解锁','墙面','地毯') or has('地砖|球场地面|草坪|草皮'):
        category('tile')
        h=1 if k=='地毯' else 16
        if h>1:slab(main,0,h-1)
        for j in range(D//4):
            for i in range(W//4):
                u=min(i,W//4-1-i)
                v=min(j,D//4-1-j)
                ink=trim if (seed>>((i+4*j)%32))&1 else main
                if k=='地毯':
                    ink=trim if min(u,v)==0 else accent if (u+v)%3==0 else main
                if has('棋格'):ink=main if (i+j)%2 else trim
                if has('菱形'):ink=trim if u==v else main
                box(ink,i*4,h-1,j*4,4,1,4)
        if k=='墙面':
            parts.clear()
            for j in range(4):
                box(trim if j==0 else main,0,j*4,0,W,4,D)
            parts.pop()
            for i in range(W//2): box(trim if (seed>>i)&1 else main,i*2,12,0,2,4,D)
    elif wall:
        category('wall')
        H=16*depth
        if k=='壁灯':
            box(wood,5,3,0,6,10,2);box(wood,7,3,2,2,2,6);lantern(X,5,Z)
        elif has('置物|隔板|餐具'):
            box(wood,0,5,0,W,2,9)
            if H>16:
                for x in (2,W-4):box(wood,x,7,0,2,H-9,2)
                box(wood,0,H-7,2,W,2,7)
            for x in range(2,W-3,5):box(trim,x,7,2,3,2+x%5,4)
        else:
            box(wood,0,0,0,W,H,2)
            box(main,1,1,2,W-2,H-2,1)
            if k=='窗户':
                box('plain_aqua',2,2,3,W-4,H-4,1)
                box(wood,X-1,1,4,2,H-2,1);box(wood,1,H//2,4,W-2,1,1)
            elif has('钟'):
                box(dark,7,7,3,1,6,1);box(dark,7,7,3,5,1,1)
            else:
                for i in range(2,W-2,2):
                    h=2+((seed>>(i%20))%max(2,H-7))
                    box(trim if i%4 else accent,i,2,3,2,h,1)
                pattern(2,2,4,W-4,H-4)
    elif ceiling:
        category('pendant')
        box(wood,X-1,7,Z-1,2,9,2)
        if k=='悬挂植物':pot(X,0,Z)
        elif k=='吊灯' or has('灯'):
            disk('*'+main,3,5,6);disk(trim,8,2,4);disk('*plain_gold',2,1,5)
        else:
            box(wood,1,8,Z-1,W-2,2,2)
            for i in range(2,W,4):
                box(wood,i,4,Z,1,4,1);box(main,i-1,1+(i%3),Z-1,3,3,3)
    elif k=='桥梁':
        category('bridge')
        for i in range(D//4):
            h=2+round(math.sin((i+.5)*4*math.pi/D)*4) if has('拱|花桥|如意') else 3
            box(main,0,h-2,i*4,W,2,4)
            for x in [0,W-2]:
                if i%3==0:box(wood,x,h,i*4,2,10,2)
                box(trim,x,h+8,i*4,2,2,4)
    elif k=='坡道' or has('台阶|斜坡'):
        category('stairs')
        for i in range(D//3):
            h=16-i
            box(main,0,0,i*3,W,h,3)
            if i%3==0:box(trim,0,h,i*3,W,1,1)
    elif k in ('单人床','躺椅') or has('床$|躺椅'):
        category('bed')
        feet(wood,5);slab(wood,5,2,1)
        box(wood,1,7,0,W-2,8,2)
        box(trim,1,7,2,W-2,3,D-3)
        box(main,1,10,D//3,W-2,2,D-D//3-1)
        box(accent,1,12,D//3,W-2,1,2)
        box(pale,3,10,3,W-6,2,min(7,D//3-2))
    elif k in ('单人椅','多人椅','摇椅','座椅') or has('椅|沙发|长凳|蒲团|方凳|踏脚凳'):
        category('seat')
        h=3 if has('蒲团|坐垫') else 7
        feet(wood,h,2);slab(wood,h,1,1)
        if has('圆|蒲团|蘑菇'):disk(main,h+1,2,7)
        else:slab(main,h+1,2,1)
        if not has('凳|蒲团|坐垫|圆椅'):
            H=7+seed%5
            for x in [1,W-3]:box(wood,x,h+3,1,2,H,2)
            box(trim,3,h+3,1,W-6,H-1,2)
            box(wood,1,h+H+3,1,W-2,1,2)
            for x in range(4,W-4,4):box(main,x,h+4,3,1,H-2,1)
            if has('沙发|扶手|双人|躺|摇|软垫'):
                for x in [1,W-3]:box(main,x,h+3,3,2,4,D-5)
                box(accent,3,h+3,4,5,5,2)
        if has('摇椅'):
            for x in [2,W-4]:box(trim,x,0,0,2,1,D)
    elif k in ('餐桌','茶几','聚餐桌','置物桌','工具台','书桌','烹饪台') or has('桌$|案几$|茶几$|置物台|边几|熨衣板'):
        category('desk')
        h=8 if k=='茶几' or has('茶几|案几') else 14
        if has('圆桌|圆几|圆茶几'):
            r=min(X,Z)
            disk(wood,0,2,r-3);box(wood,X-3,2,Z-3,6,h-2,6)
            if e['id']=='maize_round':
                disk('cloth_honey',1,8,r-2);disk('cloth_ivory',9,5,r)
                for t in range(-r,r,2):
                    size=int(math.sqrt(r*r-(t+1)**2))
                    box('@check',X-size,14,Z+t,size*2,2,2)
            else:disk(main,h,2)
        else:
            feet(wood,h,1,3)
            box(trim,1,h-3,1,W-2,3,D-2)
            slab(main,h,2)
            if k=='书桌' or has('书桌|手工图桌'):
                box(wood,1,h+2,1,W-2,7,1)
                for x in [1,X-3,X+2,W-3]:box(wood,x,h+2,2,2,7,4)
                box(trim,1,h+9,1,W-2,1,5)
                for x in [3,W-9]:
                    box(trim,x,h+2,2,6,6,4)
                    for y in [h+3,h+6]:box('plain_orange',x+2,y,6,2,1,1)
                box(pale,X-4,h+2,8,8,1,5)
                box(accent,3,h+10,2,6,1,4)
                for x in [X-6,X+4]:box(metal,x,h-2,D-1,2,1,1)
            elif has('烹饪|餐吧'):
                disk(dark,h+2,1,4);box(metal,X-2,h+3,Z-2,4,3,4)
            elif has('布|编织|野餐|露营|餐桌|星'):
                box(trim,X-2,h+2,0,4,1,D)
    elif k in ('书柜','书架','展示架','展示柜','置物架','置物柜','床头柜','厨浴柜','冰箱','家居电器','收纳箱') or has('书架|柜$|架$|橱$|货架|售货机|贩卖机|收银机|洗衣机'):
        category('storage')
        H=12 if has('矮|床头|箱|厨浴|边柜') else 24 if has('衣|大|书|售货|冰箱|置物|展示') else 16
        slab(wood,0,2,1);slab(main,H-2,2,0)
        box(wood,1,2,1,W-2,H-4,1)
        for x in [1,W-3]:box(wood,x,2,2,2,H-4,D-3)
        if has('架|书|展|售货机|贩卖机'):
            for y in range(2,H-4,7):
                box(main,3,y,2,W-6,1,D-3)
                for i in range(3,W-4,3):
                    box([trim,accent,main,wood][(seed+i+y)%4],i,y+1,D-8,2,3+(i+y)%3,6)
        else:
            for i in range(2,W-2,12):
                for y in range(2,H-2,6 if H<20 else 11):
                    box(trim,i,y,D-3,min(11,W-i-2),min(5 if H<20 else 10,H-2-y),2)
                    box(metal,i+2,y+1,D-1,2,1,1)
    elif k in ('盆栽','景观植物') or has('花瓶|花坛|盆景|花箱|花艺瓶|蔬果作物田地|藤蔓|花束|苗圃'):
        category('botanical')
        for x in range(8,W,16):
            for z in range(8,D,16):pot(x,0,z,4+seed%3)
        if k=='景观植物':
            box(wood,X-2,3,Z-2,4,15,4);disk(leaf,16,6);disk('plain_green',22,4,min(X,Z)-2)
    elif k in ('落地灯','台灯','路灯','蜡烛') or has('灯|火炬'):
        category('light')
        h=4 if k=='蜡烛' else 7 if k=='台灯' else 22 if k=='路灯' else 16
        disk(wood,0,2,5);box(wood,X-1,2,Z-1,2,h-2,2)
        if k=='蜡烛':
            box(main,X-2,2,Z-2,4,6,4);box('plain_gold',X-1,8,Z-1,2,3,2)
        elif k=='台灯' or has('罩|伞|罩灯|氛围'):
            disk('*'+main,h,5,6);disk(trim,h+5,2,5);disk('*'+pale,h+7,1,4)
        else:lantern(X,h,Z)
    elif k in ('栅栏','隔板','屏风','墙体') or has('围挡|围栏|屏风|挡板'):
        category('partition')
        H=23 if k in ('隔板','屏风','墙体') or has('屏风') else 13
        for x in [0,W-3]:
            box(wood,x,0,Z-2,3,H,4);box(trim,x,H,Z-2,3,1,4)
        if H>15:
            box(main,3,1,Z-1,W-6,H-1,2);pattern(3,4,Z+1,W-6,H-7)
        else:
            for h in [3,9]:box(main,3,h,Z-1,W-6,2,2)
            for x in range(4,W-3,4):box(trim,x,1,Z,2,11,1)
    elif k in ('拱门','景观建筑','亭子','秋千') or has('舞台|闸门|球门|感应门|合影框|装饰门|帷幔|井亭'):
        category('arch')
        H=28 if W<40 else 34
        slab(wood,0,1)
        for x in [1,W-5]:
            box(main,x,1,Z-2,4,H-1,4);box(trim,x-1,1,Z-3,6,4,6)
        box(main,0,H-4,Z-2,W,4,4)
        box(trim,0,H,Z-3,W,2,6)
        if k in ('亭子','景观建筑') or has('舞台'):
            for i in range(3):slab(main if i!=1 else trim,H+i*2,2,2*i)
            feet(wood,H,2,3)
        if k=='秋千':
            for x in [6,W-7]:box(wood,x,8,Z,1,H-12,1)
            box(trim,5,7,Z-4,W-10,2,8)
    elif k in ('水景','鱼池','池塘','喷泉','水井','浴缸','温泉','洗手池') or has('泡池|浴桶|水池|水井|足浴'):
        category('basin')
        h=3 if k in ('水景','池塘','温泉') else 10
        slab(main,0,h-1)
        slab('plain_aqua',h-1,1,2)
        for x in [0,W-2]:box(trim,x,h-1,0,2,2,D)
        for z in [0,D-2]:box(trim,2,h-1,z,W-4,2,2)
        if k=='喷泉':
            disk(main,h,8,4);disk(trim,h+8,2,7);disk('plain_aqua',h+10,1,6)
            box('plain_aqua',X-1,h+11,Z-1,2,5,2)
        if k=='水井':
            for x in [1,W-3]:box(wood,x,h,Z-1,2,13,2)
            slab(wood,h+13,2)
    elif k=='生态缸':
        category('tank')
        slab(wood,0,3,1);slab(main,3,1,1);slab(trim,14,2,1)
        for x in [1,W-2]:
            for z in [1,D-2]:box(wood,x,4,z,1,10,1)
        box('plain_aqua',2,4,1,W-4,10,1)
        for i in range(4,W-3,5):
            box(leaf,i,4,5,1,3+i%6,2);box(accent,i,6+i%4,9,3,2,1)
    elif k in ('时钟','电视','镜子','电脑','播放器','空调','微波炉') or has('留声机|显示屏|电脑|相框|台历|摄像机|钟$|电视机'):
        category('screen')
        slab(wood,0,2,3)
        box(wood,X-1,2,Z-1,2,3,2)
        box(main,1,5,Z-3,W-2,10,6)
        box('plain_aqua' if k=='镜子' else dark,2,6,Z+3,W-4,8,1)
        if k=='时钟' or has('钟'):
            box(trim,X-1,9,Z+4,1,4,1);box(trim,X-1,9,Z+4,4,1,1)
        else:pattern(2,6,Z+4,W-4,8)
    elif has('木人桩'):
        category('tool')
        disk(wood,0,2,6);box(main,X-3,2,Z-3,6,21,6)
        for y in (7,14,18):box(wood,X-1,y,Z+3,2,2,5)
        box(wood,0,15,Z-1,W,2,2)
    elif has('骰子|积木组|棋子'):
        category('figure')
        if has('棋子'):
            disk(main,0,2,6);disk(trim,2,2,4);disk(main,4,5,3)
            disk(main,9,4,5);disk(trim,13,1,3)
        elif has('骰子'):
            slab(main,0,12,2)
            box(trim,X-1,12,Z-1,2,1,2)
            for i in (4,10):
                box(trim,i,11-i//2,14,2,2,1)
                box(trim,14,i,3,1,2,2);box(trim,14,i,10,1,2,2)
        else:
            for i in range(4):
                box([main,accent,trim,wood][i],2+6*(i%2),0,2+6*(i//2),6,6,6)
            box(accent,X-3,6,Z-3,6,6,6)
    elif k in ('玩偶','玩具') or has('熊|玩偶|雪人|猫猫|娃娃|雪怪|雪菇|雪嘎嘎|雪啾啾|雕像|大兜丸像|稻草人|木人桩'):
        category('figure')
        h=6 if has('稻草人|桩|雕像') else 0
        if h:slab(wood,0,1,3);box(wood,X-1,1,Z-1,2,6,2)
        box(main,X-4,h+1,Z-3,8,7,6)
        for x in [X-5,X+1]:box(trim,x,h,Z-1,4,3,6)
        box(main,X-5,h+7,Z-4,10,8,8)
        for x in [X-4,X+2]:
            box(trim,x,h+15,Z-2,2,2,3);box(dark,x,h+11,Z+4,1,2,1)
        box(accent,X-1,h+9,Z+4,2,1,1)
        if h:
            box(wood,X-8,h+5,Z-1,16,2,2)
            box('cloth_honey',X-7,h+15,Z-6,14,1,12)
    elif has('路牌|招牌|旗|警示牌|黑板|指示牌|信息牌|广告牌|画板|画架|计分板|立牌|兔兔牌|合影板|电线杆|地图架'):
        category('sign')
        box(wood,X-5,0,Z-3,10,2,6);box(wood,X-1,2,Z-1,2,17,2)
        sign(1,13,Z-1,W-2,10)
        if has('左转|右转|直行'):
            box(pale,4,17,Z+3,8,1,1)
            box(pale,4 if has('左') else 10,16,Z+3,2,3,1)
    elif has('邮箱|邮筒|电话亭|卫生间|更衣间|小屋|谷仓|犬屋|帐篷|集装箱|岗亭'):
        category('shelter')
        h=10 if has('犬屋|邮箱|帐篷') else 20
        slab(wood,0,2,1)
        box(main,1,2,1,W-2,h,2)
        for x in [1,W-3]:box(main,x,2,3,2,h,D-5)
        if has('邮筒|邮箱'):
            box(main,3,2,D-4,W-6,h-2,2);box(dark,4,h-3,D-2,W-8,2,1)
        for i in range(4):box(trim,2*i,h+2+2*i,0,W-4*i,2,D)
    elif has('车|购物|纸鸢摊|糖人摊|摆摊|爆米花'):
        category('cart')
        for x in [1,W-3]:
            for z in [1,D-5]:box(dark,x,0,z,2,5,4)
        slab(main,4,7,2);slab(trim,11,1,1)
        box(wood,0,11,Z,2,2,D-Z)
        if has('摊|美食|爆米花'):
            for x in [2,W-4]:box(wood,x,12,2,2,11,2)
            slab(main,23,2);box(accent,4,12,4,6,5,5)
    elif has('风车|风扇|气球|遮阳伞|阳伞|花叶伞|吊伞|大伞'):
        category('canopy')
        disk(wood,0,2,5);box(wood,X-1,2,Z-1,2,21,2)
        if has('风车|风扇'):
            box(trim,X-1,11,Z+1,2,14,2);box(trim,X-7,17,Z+1,14,2,2)
            box(main,X-2,16,Z+3,4,4,2)
        elif has('气球'):
            disk(main,18,8,6);disk(trim,26,2,4)
        else:
            for i in range(3):disk(main if i!=1 else trim,19+i*2,2,min(X,Z)-2*i)
    elif has('卷纸'):
        category('stack')
        for x,z,y in ((4,5,0),(12,5,0),(8,12,0),(8,6,6)):
            disk('plain_ivory',y,6,4,x,z)
            box('oak_light',x-1,y+5,z-1,2,1,2)
    elif has('书$|书堆|伸缩木板|浮板|书法组|笔记本|板材|砖堆|抱枕|衣物堆|红包|手工纸|礼物纸|卷纸'):
        category('stack')
        for j in range(3):
            box([main,trim,accent][j],1+j,3*j,3-j,W-5,1,10)
            box(pale,2+j,3*j+1,3-j,W-6,2,10)
    elif has('篝火|火炉|壁炉|火盆|小灶|茶炉'):
        category('fire')
        slab('rock_gray',0,2,1)
        for i in range(3):box(wood,1,2,2+4*i,W-2,3,3)
        for x in range(4,W-3,3):box('plain_orange' if x%2 else metal,x,5,Z-2,2,4+x%6,4)
        if has('茶炉|小灶'):
            for x in (1,W-3):box(main,x,2,1,2,11,D-2)
            slab('iron_black',13,1)
            disk('iron_gray',14,2,5)
            if has('茶炉'):
                disk(main,16,4,4);disk(trim,20,1,3)
                box(main,X+4,18,Z-1,3,2,2)
        if has('壁炉'):
            for x in [0,W-3]:box(main,x,0,1,3,15,D-2)
            slab(trim,15,2)
    elif has('石|岩|彩宝|晶矿|假山|雪堆|沙堆|落叶堆|矿组|池边|珊瑚'):
        category('rock')
        for i in range(width*depth*3):
            x=(seed+i*7)%(W-6); z=(seed//31+i*11)%(D-6)
            height=3+(seed+i*5)%10
            box(main if i%2 else trim,x,0,z,6,height,6)
            box(main,x+1,height,z+1,4,2,4)
    elif has('筐|箱|盒|篮|篓|柜|储物|礼物|宝箱|格子|包$|背包'):
        category('crate')
        slab(main,0,8,2);slab(trim,8,2,1)
        box(metal,X-1,6,D-2,2,3,1)
        for x in [3,W-5]:box(wood,x,0,D-2,2,8,1)
        if has('礼|惊喜|红包'):box(accent,X-1,10,1,2,1,D-2);box(accent,1,10,Z-1,W-2,1,2)
    elif has('锅|壶|杯|瓶|桶|汤药|清洁剂|陶罐|茶具|饮|盆|碗|香炉|香薰|罐|缸|容器|篓'):
        category('vessel')
        r=4 if has('杯|瓶|饮') else 6
        disk(main,0,7,r);disk(trim,7,1,r+1);disk(dark,8,1,r-1)
        if has('壶|杯'):box(wood,X+r,2,Z-1,2,5,2)
        if has('壶|瓶|罐|香薰'):disk(main,9,3,3);disk(trim,12,1,4)
    elif has('仪|球$|转角镜|箭靶|鼓$'):
        category('globe')
        h=0 if has('足球') else 6
        if h:
            disk(wood,0,1,6);box(wood,X-1,1,Z-1,2,h,2)
        for j,r in enumerate([3,5,6,6,5,3]):
            disk(main if j not in (2,4) else trim,h+2*j,2,r)
        if has('仪'):box(metal,X-1,h+12,Z-1,2,2,2)
        if has('靶|镜'):box(accent,X-2,h+4,Z+6,4,4,1)
    elif has('望远镜|麦克风|工具|滚筒|扫把|小搋|消火栓|立柱|音符柱|桩|路障'):
        category('tool')
        disk(wood,0,2,5)
        size=4 if has('柱|桩|栓|障') else 1
        box(main,X-size,2,Z-size,2*size,12,2*size)
        if has('镜|滚筒|消火栓'):
            box(trim,1,12,Z-2,W-2,4,4);box(dark,0,11,Z-3,2,6,6)
        elif has('扫把|工具|小搋'):box(trim,X-5,2,Z-2,10,5,4)
        else:disk(trim,12,3,4)
    elif has('船|舟|跷跷板'):
        category('boat')
        slab(wood,0,3,3)
        for i in [1,W-3]:box(main,i,2,1,2,5,D-2)
        for i in [1,D-3]:box(trim,1,2,i,W-2,5,2)
        box(main,2,6,Z-2,W-4,2,4)
    elif has('台$|调色盘'):
        category('podium')
        h=3 if has('盘') else 10
        for j in [1,2,3]:
            if str(j)+'号' in n:h=16-3*j
        slab(main,0,h,2);slab(trim,h,1,1)
        for i in range(3):box([accent,metal,dark][i],3+i*4,h+1,Z-1,2,2,3)
    elif has('机$'):
        category('machine')
        slab(main,0,2,1)
        box(trim,1,2,1,W-2,11,5)
        box(wood,1,2,6,4,11,7);box(main,1,13,1,W-2,2,D-2)
        box(dark,3,8,13,2,2,1);box(accent,X,2,7,4,3,5)
        if has('咖啡|缝纫'):box(metal,X,10,8,2,3,2)
    elif has('堆|袋|垛'):
        category('pile')
        for i in range(6):
            x=(i%3)*4+2; z=3+(i//3)*5
            h=4+(seed>>(i*3))%7
            box(main,x,0,z,4,h,5);box(trim,x+1,h,z,2,1,5)
    else: raise ValueError(n)
    # * marks only the diffuser. Poles, mounting plates and frames stay unlit.
    if e['id']=='maize_lamp':
        for p in parts:
            if p[6]=='@gold':p[6]='*'+p[6]
    if e['lamp'] and e['style']=='storage':
        for x in range(3,W-4,5):box('*plain_gold',x,4,D-2,4,5,1)
    if e['lamp']:assert any(p[6].startswith('*') for p in parts),n
    if n=='深木三角边柜':
        parts.clear()
        for t in range(0,16,2):box(main,0,0,t,16-t,12,2)
        box(metal,7,5,9,2,1,1)
    elif n=='宝相花绘矮柜':
        for x,y in ((8,5),(6,5),(10,5),(8,3),(8,7)):box(metal,x-1,y,15,2,2,1)
    elif n=='珍珠白纱帘窗':
        for x in (1,4,W-7,W-4):box('cloth_ivory',1+x,1,5,2,H-2,2)
        box('cloth_ivory',0,H-4,5,W,4,3)
    elif n=='温暖日晕吊灯':
        for x in (0,W-2):box(metal,x,4,Z-2,2,2,4)
        for z in (0,D-2):box(metal,X-2,4,z,4,2,2)
    elif n=='兜丸挂钟':
        for x in (3,11):box(metal,x,12,3,2,4,1)
    elif n=='神秘祖传汤药':
        disk('plain_purple',9,1,5);box('plain_mint',6,10,4,2,2,2)
    elif n=='假日水桶':
        disk('plain_aqua',9,1,5)
        for x in (1,14):box('iron_gray',x,8,Z,1,6,1)
        box(wood,1,14,Z,14,1,1)
    elif n=='向日葵双耳陶罐':
        for x in (0,W-2):box(trim,x,3,Z-1,2,5,2)
    elif n=='向日葵水井':
        box('plain_honey',X-3,20,D-2,6,5,2);box('oak_dark',X-1,21,D-1,2,3,1)
    elif n=='收获蔬菜篮':
        for i in range(3):
            x=3+4*i
            box(['plain_red','plain_orange',leaf][i],x,10,5,3,3,5);box(leaf,x+1,13,6,1,1,2)
    elif n=='迎春花抽纸盒':
        box(pale,X-3,10,Z-1,6,4,2);box(pale,X-4,14,Z-2,8,1,3)
    elif n=='小蜗蜡烛':
        disk('plain_honey',1,3,7);disk('plain_red',4,1,6)
    elif n=='毛绒生日玩偶台':
        for i in range(3):box('cloth_rose' if i!=1 else metal,X-3+i,15+2*i,Z-3+i,6-2*i,2,6-2*i)
    elif has('猫猫凳'):
        for x in (2,11):box(trim,x,10,2,3,2,3)
        box('cloth_rose',5,10,6,6,1,5)
        for x in (4,7,10):box('cloth_rose',x,10,4,2,1,2)
    elif n=='菇木小圆凳':
        for x,z in ((4,6),(9,4),(8,10)):box(pale,x,10,z,3,1,2)
    elif n=='童真玩偶凳':
        for x in (4,10):box(dark,x,10,5,2,1,2)
        box('cloth_rose',6,10,9,4,1,2)
    elif n=='迎财纳福方凳':
        for i in (2,12):
            box(metal,i,10,2,2,1,12)
            box(metal,4,10,i,8,1,2)
    elif n=='碎花小圆凳':
        for x,z in ((5,8),(9,5),(9,10)):box('cloth_rose',x,10,z,2,1,2)
    elif has('置景板'):
        box(main,5,1,Z-1,W-10,H-5,2)
        pattern(6,3,Z+1,W-12,H-8)
    return parts

def model(parts, inventory=False, bounds=None, lit=True):
    elements=[]
    textures={}
    if inventory:
        w,h,d=bounds
        div=2**max(0,math.ceil(math.log2(max(bounds)/16)))
        shift=[8-(s/2)/div for s in bounds]
    for *b,m in parts:
        bulb=m.startswith('*')
        if bulb:m=m[1:] if lit else 'plain_silver'
        tex='xbgd:item/star_'+m[1:] if m.startswith('@') else 'xbgd:block/furn/'+m
        key=m.lstrip('@')
        textures[key]=tex
        textures.setdefault('particle',tex)
        def face(i,j):
            return {'texture':'#'+key,'uv':[b[i]%16,b[j]%16,b[i]%16+b[i+3]-b[i],b[j]%16+b[j+3]-b[j]]}
        a,c,e=face(0,1),face(2,1),face(0,2)
        if inventory:b=[n/div+shift[i%3] for i,n in enumerate(b)]
        elements.append({'from':b[:3],'to':b[3:],'faces':dict(north=a,south=a,east=c,west=c,up=e,down=e)})
        if bulb and lit and not inventory:elements[-1]['shade']=False
    data=dict(parent='minecraft:block/block',textures=textures,elements=elements)
    if inventory:
        scale=round(12*div/max(bounds),3)
        data.update(gui_light='front',display=dict(gui=dict(rotation=[26,33,0],scale=[scale]*3)))
    return data

def resolve_overlaps(local):
    # Cut each earlier box around the later details. Avoid coplanar surfaces
    # without shrinking faces off the 1/16 grid or changing their UV scale.
    visible=[]
    for p in local:
        cut=[]
        for q in visible:
            if any(q[i+3]<=p[i] or p[i+3]<=q[i] for i in range(3)):
                cut.append(q)
                continue
            q=q.copy()
            for i in range(3):
                if q[i]<p[i]:
                    strip=q.copy()
                    strip[i+3]=q[i]=p[i]
                    cut.append(strip)
                if q[i+3]>p[i+3]:
                    strip=q.copy()
                    strip[i]=q[i+3]=p[i+3]
                    cut.append(strip)
        visible=cut+[p]
    return visible

def bake(e):
    parts=build(e)
    ident=e['id']
    w,d=e['width'],e['depth']
    cells=defaultdict(list)
    for x,y,z,u,v,t,m in parts:
        for a in range(x//16,(u-1)//16+1):
            for b in range(y//16,(v-1)//16+1):
                for c in range(z//16,(t-1)//16+1):
                    cells[a,b,c].append([max(x-16*a,0),max(y-16*b,0),max(z-16*c,0),
                                          min(u-16*a,16),min(v-16*b,16),min(t-16*c,16),m])
    for a in range(w):
        for c in range(d):
            if not cells[a,0,c]:
                # A base plate keeps the catalogue footprint occupied at ground level.
                cells[a,0,c].append([0,0,0,16,1,16,'oak_brown'])
    e['cells']=[]
    inventory=[]
    for index,((a,b,c),local) in enumerate(sorted(cells.items())):
        local=resolve_overlaps(local)
        assert 0<=a<w and 0<=c<d and local
        for part in local:
            assert all(0<=part[i]<part[i+3]<=16 for i in range(3))
            inventory.append([q+16*(a,b,c)[j%3] for j,q in enumerate(part[:6])]+[part[6]])
        uid=ident if index==0 else f'{ident}_part_{index}'
        emit(art+'models/block/furn/'+uid+'.json',model(local))
        bulb=any(p[6].startswith('*') for p in local)
        if bulb:emit(art+'models/block/furn/'+uid+'_off.json',model(local,lit=False))
        variants={}
        for i in range(4):
            for lit in ([True,False] if e['lamp'] else [True]):
                state=f'turn={i}'+(',lit='+str(lit).lower() if e['lamp'] else '')
                model_id=uid+('_off' if bulb and not lit else '')
                variants[state]={'model':'xbgd:block/furn/'+model_id,'y':(i+2)%4*90}
        emit(art+'blockstates/'+uid+'.json',{'variants':variants})
        e['cells'].append(dict(x=a,y=b,z=c,bulb=bulb,boxes=[p[:6] for p in local]))
        zh['block.xbgd.'+uid]=e['name']
        en['block.xbgd.'+uid]=e['en']
    if e['style']!='classic':
        file='models/item/'+('furn/' if ident in ('maize_round','maize_desk') else '')+ident+'.json'
        emit(art+file,model(inventory,True,(w*16,max(p[4] for p in inventory),d*16)))
    tags[e['group']].append('xbgd:'+ident)

if __name__=='__main__':
    zh,en,tags={},{},defaultdict(list)
    for e in catalog['entries']:bake(e)
    for name,ident in catalog['extra'].items():
        zh['item.xbgd.'+ident]=name
        en['item.xbgd.'+ident]=ident.replace('_',' ').title()
        if name=='寒松木':parts=[[3,5,5,13,10,10,'oak_honey'],[5,10,6,14,13,9,'oak_light'],[2,6,6,3,9,9,'oak_light']]
        elif '木' in name or '枝' in name:parts=[[3,5,5,13,10,10,'oak_brown'],[5,10,6,14,13,9,'oak_light']]
        elif any(word in name for word in ['花','兰','矮牵牛','苋','蕉','苇']):
            tint=next((c for code,c in colors.items() if code[0] in name),'purple')
            parts=[[7,1,7,9,11,9,'plain_green'],[4,9,5,12,13,11,'cloth_'+tint],[6,12,7,10,14,9,'plain_gold']]
        elif name=='纯净雪花':parts=[[3,7,7,13,9,9,'plain_ice'],[7,3,7,9,13,9,'plain_ice'],[6,6,6,10,10,10,'plain_ivory']]
        elif '封面' in name:parts=[[3,2,7,13,14,8,'plain_red'],[6,7,8,10,10,9,'iron_gold']]
        else:
            base='rock_red' if '朱砂' in name else 'iron_ice'
            parts=[[3,4,4,12,11,12,base],[6,11,6,11,14,10,base]]
        emit(art+'models/item/'+ident+'.json',model(parts,True,(16,16,16)))
    emit('data/xbgd/tags/item/backpack/materials/furniture_supplies.json',
         {'values':['xbgd:'+ident for ident in catalog['extra'].values()]})
    for g,ids in tags.items():
        emit('data/xbgd/tags/item/backpack/furniture/catalog_'+g+'.json',{'values':ids})
    for code,data in [('zh_cn',zh),('en_us',en)]:emit('assets/xbgd_furniture/lang/'+code+'.json',data)
    emit('xbgd-furniture.json',dict(extra=list(catalog['extra'].values()),designs=catalog['entries']))
    if out.resolve()==(root/'build/generated/furniture').resolve():
        for folder in ('blockstates','models/block/furn'):
            for f in (out/art/folder).glob('*.json'):
                if '_part_' not in f.name and not f.name.endswith('_off.json'):continue
                if f not in written and f.resolve().is_relative_to(out.resolve()):f.unlink()
    print(f'{len(catalog["entries"])} designs, {len(zh)-len(catalog["extra"])} block parts, {len(stats)} model families.')
