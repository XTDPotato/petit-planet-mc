return { p ->
    def box = p.box, leaf = p.leaf, stem = p.stem
    def blade = { name,x,y,z,w,d,material,angle=0,axis='z',pivot=null,turn=0 ->
        leaf(name,x,y,z,w,d,material,angle,axis,pivot,turn)
    }
    def fruit = { name,x,y,z,w,h,material ->
        [box("${name}_belly",[x,y+1,z+1],[x+w,y+h-1,z+w-1],material),
         box("${name}_front",[x+1,y+1,z],[x+w-1,y+h-1,z+1],material),
         box("${name}_back",[x+1,y+1,z+w-1],[x+w-1,y+h-1,z+w],material),
         box("${name}_shoulder",[x+1,y+h-1,z+1],[x+w-1,y+h,z+w-1],material),
         box("${name}_base",[x+1,y,z+1],[x+w-1,y+1,z+w-1],material)]
    }
    def setFruit = { model, groups, int count ->
        groups.take(count).eachWithIndex { pieces, index -> model.addAll(p.group(pieces,index+1)) }
        model
    }
    def offshoot = { name,x,y,z,dx,dz,material='stem' ->
        box(name,[x,y,z],[x+dx,y+1,z+dz],material)
    }
    def sprout = { List model, int height, String material='sprout' ->
        model + [stem('young_stem',7,0,8,height),
                 blade('cotyledon_l',4,height,7,4,3,material,-22.5,'z',[8,height,8],180),
                 blade('cotyledon_r',7,height,7,5,3,material,22.5,'z',[8,height,8])]
    }

    def melon = { int stage,int count ->
        def parts = []
        if (stage == 0) return parts + [
            box('seed_leaf_a',[5,1,5],[8,2,7],'lime',22.5,'z',[8,1,7]),
            box('seed_leaf_b',[8,1,5],[11,2,7],'lime',-22.5,'z',[8,1,7]),
            box('seed_leaf_c',[7,1,8],[10,2,10],'lime',22.5,'x',[8,1,8])]
        if (stage == 1) return sprout(parts,2) + [
            box('main_vine',[7,1,8],[8,7,9],'stem',-45,'z',[7,1,8]),
            box('vine_elbow',[10,4,8],[11,8,9],'stem',22.5,'z',[11,5,8]),
            offshoot('tendril',7,7,8,3,1),
            box('small_bud',[6,5,7],[8,7,9],'gold'),
            blade('tendril_leaf',6,8,8,4,2,'leaf',22.5,'x',[8,8,9])]
        if (stage == 3) return parts + [
            box('dry_vine',[7,0,8],[8,7,9],'stem',-22.5,'z',[8,0,8]),
            blade('wilted_climber',8,5,7,5,3,'dry',-45,'z',[9,5,8]),
            blade('fallen_leaf',4,1,4,5,3,'dry',22.5,'x',[7,1,7],90)]
        parts += [offshoot('ground_vine',5,1,7,7,2),stem('leaf_node',7,1,8,6),
                  blade('ground_leaf',4,2,4,6,4,'leaf',22.5,'x',[8,2,8],90),
                  blade('vine_leaf_left',3,7,6,5,4,'leaf',-22.5,'z',[8,7,8],180),
                  blade('vine_leaf_right',7,7,8,6,4,'leaf',22.5,'z',[8,7,8])]
        def groups = [[8,1,4,6,6],[3,2,6,5,5],[8,2,10,4,5]].collect { x,y,z,w,h ->
            fruit('honey_melon',x,y,z,w,h,'gold') + [stem('fruit_stem',x+w.intdiv(2),y+h,z+w.intdiv(2),1),
                blade('fruit_leaf',x+1,y+h,z,4,3,'leaf',22.5,'z',[x+2,y+h,z+2],180)]
        }
        setFruit(parts,groups,count)
    }

    def pineapple = { int stage,int count ->
        def parts = []
        def rosette = { int height,String material ->
            [blade('long_leaf_n',7,height,3,2,6,material,-45,'x',[8,height,8],90),
             blade('long_leaf_w',3,height,7,5,2,material,-22.5,'z',[8,height,8],180),
             blade('long_leaf_e',7,height,8,6,2,material,22.5,'z',[8,height,8]),
             blade('long_leaf_s',8,height,7,2,6,material,22.5,'x',[8,height,8],270)]
        }
        if (stage == 0) return parts + [
            blade('spike_l',5,1,7,3,2,'sprout',-45,'z',[8,1,8],180),
            blade('spike_r',7,1,7,4,2,'leaf',45,'z',[8,1,8]),
            blade('spike_mid',7,1,6,2,4,'sprout',45,'x',[8,1,8],90)]
        if (stage == 1) return parts + rosette(1,'leaf') + [
            blade('new_upright_spike',7,1,7,2,4,'sprout',45,'x',[8,1,8],90)]
        if (stage == 3) return parts + [stem('wilted_core',7,1,8,3),
            blade('drooped_leaf_n',7,2,3,2,6,'dry',22.5,'x',[8,2,8],90),
            blade('drooped_leaf_e',7,2,8,6,2,'dry',-22.5,'z',[8,2,8]),
            blade('dead_outer_leaf',3,1,7,5,3,'dry',0,'z',null,180)]
        parts += rosette(2,'leaf') + [stem('rosette_core',7,0,8,6),
            blade('outer_spear',5,4,4,7,2,'leaf',22.5,'x',[8,4,8])]
        def groups = [[4,3,4,5,6],[9,4,8,5,6],[4,5,9,5,6]].collect { x,y,z,w,h ->
            int top = y+h, cx = x+2, cz = z+2
            [stem('short_stalk',cx,1,cz,y),
             box('scaly_core',[x,y+1,z],[x+w,y+h-1,z+w],'pineapple'),
             box('rounded_base',[x+1,y,z+1],[x+w-1,y+1,z+w-1],'pineapple'),
             box('upper_taper',[x+1,y+h-1,z+1],[x+w-1,top,z+w-1],'pineapple'),
             blade('crown_l',cx-2,top,cz-1,3,2,'leaf',-45,'z',[cx,top,cz],180),
             blade('crown_r',cx,top,cz,4,2,'sprout',45,'z',[cx,top,cz]),
             blade('crown_lance',cx-1,top,cz-1,2,5,'leaf',45,'x',[cx,top,cz],270)]
        }
        setFruit(parts,groups,count)
    }

    def cabbage = { int stage,int count ->
        def parts = []
        if (stage == 0) return sprout(parts,2)
        if (stage == 1) return sprout(parts,2,'leaf') + [
            blade('young_cup_front',6,2,4,4,5,'sprout',-22.5,'x',[8,2,8],90),
            blade('young_cup_back',6,2,7,4,5,'leaf',45,'x',[8,2,8],270)]
        if (stage == 3) return parts + [
            stem('dry_core',7,1,8,2),
            blade('limp_outer_leaf',4,2,6,6,5,'dry',-22.5,'z',[8,2,8],180),
            blade('collapsed_inner_leaf',7,2,7,6,4,'dry',22.5,'x',[8,2,8])]
        parts += [blade('base_l',2,2,7,6,5,'leaf',22.5,'z',[8,2,8],180),
                  blade('base_r',7,2,6,7,5,'leaf',-22.5,'z',[8,2,8])]
        if (count == 0) return parts + [
            stem('regrowth_stem',7,0,8,3),
            blade('outer_front',5,2,3,6,5,'leaf',-22.5,'x',[8,2,8],90),
            blade('outer_back',5,2,8,6,5,'sprout',22.5,'x',[8,2,8],270)]
        def heads = [[4,1,3],[9,1,7],[4,2,9]].collect { x,y,z ->
            fruit('rolled_heart',x,y,z,5,5,'sprout') + [
                blade('wrapper_left',x-1,y+2,z,4,5,'leaf',-45,'z',[x+2,y+2,z+2],180),
                blade('wrapper_right',x+2,y+2,z,4,5,'leaf',45,'z',[x+2,y+2,z+2]),
                blade('inner_fold',x,y+4,z+1,4,4,'sprout',22.5,'x',[x+2,y+4,z+2],90)]
        }
        setFruit(parts,heads,count)
    }

    def strawberry = { int stage,int count ->
        def parts = []
        if (stage == 0) return sprout(parts,2)
        if (stage == 1) return parts + [
            box('inclined_crown',[7,0,8],[8,7,9],'stem',22.5,'z',[7,1,8]),
            blade('compound_l',2,5,7,5,4,'leaf',-22.5,'z',[6,5,8],180),
            blade('compound_top',4,7,7,5,4,'sprout',22.5,'z',[5,7,8]),
            blade('compound_mid',4,4,4,3,6,'leaf',-22.5,'x',[6,4,9],90)]
        if (stage == 3) return parts + [
            box('lean_stem',[7,0,8],[8,7,9],'stem',22.5,'z',[7,1,8]),
            blade('wilted_trifoliate',1,5,6,5,4,'dry',-45,'z',[5,6,8],180),
            blade('wilted_runner',6,1,4,5,4,'dry',22.5,'x',[8,2,8],90)]
        parts += [stem('crown',7,0,8,11),
                  blade('trifoliate_l',2,10,7,6,4,'leaf',-22.5,'z',[8,10,8],180),
                  blade('trifoliate_r',7,10,7,6,4,'leaf',22.5,'z',[8,10,8]),
                  blade('trifoliate_n',5,10,3,4,6,'leaf',-22.5,'x',[8,10,8],90),
                  blade('trifoliate_s',6,10,8,4,5,'sprout',22.5,'x',[8,10,8],270),
                  stem('flower_pedicel',8,10,9,2),
                  offshoot('petals_ew',7,12,9,3,1,'cream'),
                  offshoot('petals_ns',8,12,8,1,3,'cream'),
                  box('flower_center',[8,13,9],[9,14,10],'gold')]
        def berries = [
            [5,5,4,offshoot('hanger',6,9,5,2,4)],
            [9,6,8,offshoot('hanger',8,10,9,3,1)],
            [3,6,8,offshoot('hanger',4,10,9,4,1)]
        ].collect { x,y,z,branch ->
            [branch,
             box('berry_tip',[x+1,y,z+1],[x+3,y+1,z+3],'berry'),
             box('berry_lower',[x,y+1,z+1],[x+4,y+2,z+3],'berry'),
             box('berry_broad',[x,y+2,z],[x+4,y+4,z+4],'berry'),
             blade('berry_calyx',x,y+4,z,4,4,'leaf',0)]
        }
        setFruit(parts,berries,count)
    }

    def dragonFruit = { int stage,int count ->
        def parts = []
        if (stage < 2) {
            int rise = stage == 0 ? 5 : 8
            return parts + [box('juvenile_rib',[7,0,7],[9,rise,9],'stem'),
                box('juvenile_facet',[8,1,6],[9,rise-1,7],'lime'),
                box('shoot_crown',[7,rise,7],[8,rise+1,9],'sprout'),
                box('areole_low',[6,2,7],[7,3,8],'cream'),
                box('areole_high',[9,rise-2,8],[10,rise-1,9],'cream')]
        }
        if (stage == 3) return parts + [
            box('dry_lean',[7,0,7],[9,7,9],'dry_soil',22.5,'z',[8,1,8]),
            box('dried_rib',[6,2,7],[7,5,8],'stake',22.5,'z',[8,1,8]),
            box('shrivelled_tip',[6,7,7],[7,8,8],'stake')]
        parts += [box('column',[7,1,7],[10,14,10],'stem'),
                  box('near_rib',[8,2,6],[9,13,7],'lime'),
                  box('outer_rib',[10,2,8],[11,13,9],'leaf'),
                  box('tapered_tip',[8,14,8],[10,15,10],'sprout'),
                  box('areole_n',[8,11,5],[9,12,6],'cream'),
                  box('areole_s',[7,7,10],[8,8,11],'cream'),
                  box('flower_anther',[6,5,7],[7,6,8],'gold'),
                  offshoot('flower_petal',5,5,8,3,1,'cream'),
                  box('flower_chalice',[6,4,8],[7,7,9],'cream')]
        def fruits = [
            [10,3,8,box('short_arm',[10,5,8],[13,6,9],'stem'),22.5],
            [3,7,5,box('short_arm',[5,9,7],[8,10,8],'stem'),-22.5],
            [10,10,8,box('short_arm',[9,12,8],[12,13,9],'stem'),22.5]
        ].collect { x,y,z,branch,angle ->
            fruit('pink_bracts',x,y,z,4,4,'pink') + [branch,
                blade('tipped_bract_l',x-1,y+3,z,4,3,'sprout',-45,'z',[x+1,y+3,z+2],180),
                blade('tipped_bract_r',x+1,y+4,z+1,4,3,'lime',angle,'z',[x+2,y+4,z+2]),
                blade('tipped_bract_back',x,y+3,z+2,3,4,'leaf',22.5,'x',[x+2,y+3,z+2],270)]
        }
        setFruit(parts,fruits,count)
    }
    [melon:melon, pineapple:pineapple, cabbage:cabbage, strawberry:strawberry, dragon_fruit:dragonFruit]
}
