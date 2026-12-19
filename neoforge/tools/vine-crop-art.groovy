return { p ->
    def box = p.box
    def leaf = p.leaf
    def stem = p.stem
    def finish = { parts, groups, int count ->
        groups.take(count).eachWithIndex { group, i -> parts.addAll(p.group(group, i+1)) }
        parts
    }
    def wilt = { int height ->
        [box('wilt_stem',[7,0,8],[8,height,9],'stem',22.5,'z',[8,0,8]),
            leaf('curl_tip',3,height-1,7,4,3,'dry',-45,'z',[5,height-1,8]),
            leaf('drooping_leaf',6,4,7,4,3,'dry',-22.5,'z',[6,4,8]),
            leaf('fallen_leaf',8,1,4,4,3,'dry',22.5,'y',[8,1,7])]
    }
    def stakedSprout = { int stage, boolean broad ->
        int h = stage == 0 ? 3 : 6
        int d = broad ? 4 : 3
        def model = [stem('bamboo',8,0,9,13,'stake'),stem('young_vine',7,0,8,h),
            leaf('cotyledon_left',3,2,7,5,d,'sprout',-22.5,'z',[8,2,8]),
            leaf('cotyledon_right',7,2,7,5,d,'sprout',22.5,'z',[7,2,8])]
        if (stage == 1) model += [leaf('upper_left',3,h,7,5,d,'leaf',-22.5,'z',[8,h,8]),
            leaf('upper_right',7,h,6,5,d,'leaf',22.5,'z',[7,h,8]),
            leaf('forward_leaf',5,4,4,4,4,'sprout',22.5,'x',[7,4,8])]
        model
    }
    def woodySprout = { int stage, boolean wide ->
        int h = stage == 0 ? 3 : 6
        int d = wide ? 4 : 2
        def model = [box('shoot',[7,0,8],[8,h+1,9],'stem',22.5,'z',[8,0,8]),
            leaf('new_leaf_left',7-(wide ? 4 : 3),h-1,7,4,d,'sprout',-45,'z',[7,h-1,8]),
            leaf('new_leaf_right',7,h,7,4,d,'sprout',22.5,'z',[7,h,8])]
        if (stage == 1) model += [leaf('low_front_leaf',5,3,4,4,4,'leaf',22.5,'x',[7,3,8]),
            leaf('low_back_leaf',5,4,8,4,4,'leaf',-22.5,'x',[7,4,8])]
        model
    }
    def fork = { int x,int y,int z ->
        [box('branch_x',[Math.min(7,x),y,8],[Math.max(7,x)+1,y+1,9],'stem'),
         box('branch_z',[x,y,Math.min(8,z)],[x+1,y+1,Math.max(8,z)+1],'stem')]
    }
    def berry = { int x,int y,int z,int width,int height,String color ->
        [box('berry_base',[x+1,y,z+1],[x+width-1,y+1,z+width-1],color),
         box('berry_left',[x,y+1,z+1],[x+1,y+height-1,z+width-1],color),
         box('berry_core',[x+1,y+1,z],[x+width-1,y+height-1,z+width],color),
         box('berry_right',[x+width-1,y+1,z+1],[x+width,y+height-1,z+width-1],color),
         box('berry_crown',[x+1,y+height-1,z+1],[x+width-1,y+height,z+width-1],color)]
    }
    def hanging = { int x,int y,int z,int w,int h,String color ->
        int cx = x+w.intdiv(2), cz = z+w.intdiv(2), top = y+h
        berry(x,y,z,w,h,color) + [box('calyx',[cx-1,top-1,cz-1],[cx+2,top,cz+2],'leaf'),
            stem('fruit_stem',cx,top,cz,1)] + fork(cx,top+1,cz)
    }

    def passionFruit = { int stage,int count ->
        if (stage == 3) return wilt(8)
        if (stage < 2) return stakedSprout(stage,false)
        def model = [stem('stake',8,0,9,12,'stake'),stem('passion_vine',7,0,8,14),
            leaf('low_left_leaf',2,5,6,6,5,'leaf',22.5,'z',[8,5,8]),
            leaf('low_front_leaf',5,5,3,5,6,'leaf',-22.5,'x',[7,5,8]),
            leaf('low_right_leaf',7,5,7,6,5,'leaf',-22.5,'z',[7,5,8]),
            leaf('upper_left_leaf',4,13,7,4,3,'sprout',-22.5,'z',[8,13,8]),
            leaf('upper_right_leaf',7,13,8,5,4,'leaf',22.5,'z',[7,13,8])]
        finish(model,[hanging(8,5,3,6,5,'purple'),hanging(2,8,6,5,4,'purple'),hanging(9,9,9,5,4,'purple')],count)
    }
    def blueberry = { int stage,int count ->
        if (stage == 3) return wilt(8)
        if (stage < 2) return woodySprout(stage,false)
        def model = [box('blueberry_trunk',[7,0,7],[9,8,9],'stem'),stem('central_shoot',7,8,8,5),
            leaf('low_leaf',7,4,8,4,3,'leaf',22.5,'z',[8,4,9]),
            leaf('left_crown',2,12,6,6,3,'sprout',-22.5,'z',[8,12,8]),
            leaf('right_crown',7,12,8,6,3,'sprout',22.5,'z',[7,12,8]),
            leaf('back_crown',6,12,8,3,5,'leaf',-22.5,'x',[8,12,8])]
        def cluster = { int x,int y,int z,int w ->
            int cx = x+w.intdiv(2), cz = z+w.intdiv(2), h = 4
            berry(x,y,z,w,h,'blue') + [stem('berry_neck',cx,y+h,cz,1),
                box('blossom_scar',[cx-1,y+1,z-1],[cx+1,y+3,z],'blue')] + fork(cx,y+h+1,cz)
        }
        finish(model,[cluster(4,6,3,5),cluster(2,8,8,4),cluster(10,8,8,4)],count)
    }
    def pepper = { int stage,int count ->
        if (stage == 3) return wilt(7)
        if (stage < 2) return woodySprout(stage,true)
        def model = [stem('pepper_main',7,0,8,13),
            leaf('left_fan',2,9,6,6,4,'leaf',-22.5,'z',[8,9,8]),
            leaf('right_fan',7,10,8,6,4,'leaf',22.5,'z',[7,10,8]),
            leaf('tip_leaf',5,13,7,5,3,'sprout',22.5,'z',[7,13,8]),
            leaf('lower_leaf',7,4,5,5,3,'leaf',-22.5,'x',[8,4,8])]
        def pod = { int x,int y,int z,int direction ->
            int tip = x+(direction < 0 ? -1 : 2)
            [box('pepper_tip',[tip,y,z+1],[tip+1,y+2,z+2],'red'),
             box('pepper_curve',[x,y+1,z+1],[x+3,y+3,z+2],'red'),
             box('pepper_body',[x,y+2,z],[x+3,y+5,z+3],'red'),
             box('pepper_calyx',[x,y+5,z],[x+3,y+6,z+3],'leaf'),stem('pepper_pedicel',x+1,y+6,z+1,1)] +
                fork(x+1,y+7,z+1)
        }
        finish(model,[pod(7,3,4,-1),pod(3,4,7,-1),pod(10,5,8,1)],count)
    }
    def eggplant = { int stage,int count ->
        if (stage == 3) return wilt(9)
        if (stage < 2) return woodySprout(stage,true)
        def model = [box('eggplant_trunk',[7,0,8],[9,8,10],'stem'),stem('eggplant_tip',7,8,8,5),
            leaf('crown_west',2,11,6,6,5,'leaf',22.5,'z',[8,11,8]),
            leaf('crown_east',7,11,7,6,5,'leaf',-22.5,'z',[7,11,8]),
            leaf('crown_top',5,13,7,5,4,'sprout',-22.5,'z',[8,13,8]),
            leaf('crown_front',5,10,4,5,5,'leaf',22.5,'x',[8,10,8])]
        def aubergine = { int x,int y,int z ->
            [box('chubby_base',[x+1,y,z+1],[x+3,y+1,z+3],'purple'),
             box('bulb_sides',[x,y+1,z+1],[x+4,y+4,z+3],'purple'),
             box('bulb_front_back',[x+1,y+1,z],[x+3,y+4,z+4],'purple'),
             box('narrow_neck',[x+1,y+4,z+1],[x+3,y+6,z+3],'purple'),
             box('aubergine_cap',[x+1,y+6,z+1],[x+3,y+7,z+3],'leaf'),
             stem('fruit_stem',x+2,y+7,z+2,1)] + fork(x+2,y+8,z+2)
        }
        finish(model,[aubergine(6,3,3),aubergine(3,4,8),aubergine(10,4,8)],count)
    }
    def cucumber = { int stage,int count ->
        if (stage == 3) return wilt(8)
        if (stage < 2) return stakedSprout(stage,true)
        def model = [stem('bamboo',8,0,9,13,'stake'),stem('cucumber_vine',7,0,8,14),
            leaf('fan_left',2,4,6,6,5,'leaf',22.5,'z',[8,4,8]),
            leaf('fan_right',7,4,7,7,6,'leaf',-22.5,'z',[7,4,8]),
            leaf('fan_forward',4,4,2,6,6,'sprout',-22.5,'x',[8,4,8]),
            leaf('tip_west',4,13,7,4,3,'sprout',-22.5,'z',[8,13,8]),
            leaf('tip_east',7,13,7,4,3,'leaf',22.5,'z',[7,13,8])]
        def green = { int x,int y,int z,int h ->
            [box('blossom_end',[x+1,y,z+1],[x+2,y+1,z+2],'gold'),
             box('cucumber_taper',[x+1,y+1,z+1],[x+3,y+2,z+3],'rind'),
             box('cucumber_body',[x,y+2,z+1],[x+4,y+h-1,z+3],'rind'),
             box('cucumber_face',[x+1,y+2,z],[x+3,y+h-1,z+4],'lime'),
             box('cucumber_neck',[x+1,y+h-1,z+1],[x+3,y+h,z+3],'rind'),
             stem('cucumber_pedicel',x+2,y+h,z+2,1)] + fork(x+2,y+h+1,z+2)
        }
        finish(model,[green(6,3,3,8),green(3,5,7,6),green(10,4,7,7)],count)
    }
    [passion_fruit:passionFruit,blueberry:blueberry,pepper:pepper,eggplant:eggplant,cucumber:cucumber]
}
