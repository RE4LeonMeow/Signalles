"""Apply Signalles UI, input and presentation edits to the local renderer copy."""
from pathlib import Path
def patch(name,data,change):
    if name=='dm/host/loader.c':
        # Before the code is sealed read-only.
        data=change(data,'static void map_image(module_t *m, const char *dir) {\n    char path[1024]; snprintf(path, sizeof path, "%s/%s.patched.bin"',
            Path(__file__).with_name('aim.c').read_text()+'''static void sg_aim(module_t *m) {
    if (!strcmp(m->name, "main")) LOG("[Signalles] first-person camera fix %s", sg_aim_patch(m->name, m->build_id, m->base, m->size) ? "on" : "left out, other game code");
}
static void map_image(module_t *m, const char *dir) {
    char path[1024]; snprintf(path, sizeof path, "%s/%s.patched.bin"''')
        for line in ('memcpy(a, raw + fl, sz - fl); free(raw); revert_cuts(m, dir);','memcpy(m->base, raw, sz); free(raw); revert_cuts(m, dir);'):
            data=change(data,line,line+' sg_aim(m);')
    if name=='dm/android/front_android.c':
        # Gameplay taps never rewrite layout preferences. Reposition in Touch Editor.
        first=data.index(b'// dragging the menu button:')
        last=data.index(b'// ---- controllers attached:',first)
        data=data[:first]+b'static int menu_pointer=-1;\n'+data[last:]
        data=change(data,'menu_grab(id, &OV_CTLS[c], tx, ty, W, H);','menu_pointer=id;')
        first=data.index(b'                if (id == g_drag.id && g_drag.moved)')
        last=data.index(b'            }',first)
        data=data[:first]+b'                open = act != AMOTION_EVENT_ACTION_CANCEL;\n                if(menu_pointer==id)menu_pointer=-1;\n'+data[last:]
        data=change(data,'if (id == g_drag.id) {','if (id == menu_pointer) {')
        data=change(data,'menu_drag(k, x, y, W, H);','')
        data=change(data,'a tap opens the menu; a drag leaves the button where it is','pause on release, leave position unchanged')
        data=change(data,'static void go_background(void) {','static void signalless_release_touch(void);\nstatic void go_background(void) {')
        data=change(data,'(void)a; go_background(); dm_perf_gpu_release();','(void)a; go_background(); signalless_release_touch(); dm_perf_gpu_release();')
        data=change(data,'static uint64_t key_bit(int32_t k) {','''// Source positions follow the Android gamepad mapping in key_bit. Remap
// only game input so the player can always navigate pause and text entry.
static const char *signalless_map;
static uint64_t signalless_buttons(uint64_t in) {
    if (!signalless_map) return in;
    uint64_t out=in & ~0xffffull;
    for (unsigned i=0; i<16; i++) if(in & (1ull<<i)){
        char c=signalless_map[i];
        if(c!='x') out |= 1ull<<(c<='9'?c-'0':c-'a'+10);
    }
    return out;
}
static uint64_t key_bit(int32_t k) {''')
        data=change(data,'if (pad_labels()) switch (k)', 'if ((!signalless_map || atomic_load(&g_menu) || atomic_load(&g_tx_on)) && pad_labels()) switch (k)')
        data=change(data,'dm_pad_set_player(p, b, lx, -ly, rx, -ry);','''if(signalless_map){
        b=signalless_buttons(b);
        if(signalless_map[16]=='1'){int32_t x=lx,y=ly;lx=rx;ly=ry;rx=x;ry=y;}
        if(signalless_map[17]=='1')ly=-ly;
        if(signalless_map[18]=='1')ry=-ry;
    }
    dm_pad_set_player(p, b, lx, -ly, rx, -ry);''')
        data=change(data,'static _Atomic uint64_t g_touch_btn;', '''static _Atomic uint64_t signalless_latched;
static uint64_t signalless_mask;
static _Atomic uint64_t g_touch_btn;
static void signalless_release_touch(void) {
    atomic_store(&signalless_latched,0);
    atomic_store(&g_touch_btn,0);
    for(int b=0;b<16;b++)atomic_store(&g_press_t[b],0);
    dm_input_set(0,0,0,0,0);
}
''')
        data=data.replace(b'atomic_store(&g_touch_btn, 0);',b'atomic_store(&g_touch_btn, 0); atomic_store(&signalless_latched, 0);')
        data=change(data,'static void touch_event(AInputEvent *e) {','''static void touch_event(AInputEvent *e) {
    uint64_t tapped=0;''')
        data=change(data,'g_ptr_ctl[id] = c + 1;', '''g_ptr_ctl[id] = c + 1;
            if(c>=0 && OV_CTLS[c].kind==OV_BUTTON)tapped=OV_CTLS[c].btn & signalless_mask;''')
        data=change(data,'uint64_t previous = atomic_exchange(&g_touch_btn, btn);','''if (act==AMOTION_EVENT_ACTION_CANCEL) atomic_store(&signalless_latched,0);
    else if(tapped) atomic_fetch_xor(&signalless_latched,tapped);
    btn=(btn & ~signalless_mask) | atomic_load(&signalless_latched);
    uint64_t previous = atomic_exchange(&g_touch_btn, btn);''')
        data=change(data,'if (down) dm_haptics_android_tap();   // a tick','if (down || tapped) dm_haptics_android_tap();   // a tick')
        data=change(data,'    atomic_store(&g_overlay, 0);\n    dm_haptics_android_device(device);','''    if(atomic_load(&signalless_latched))signalless_release_touch();
    atomic_store(&g_overlay, 0);
    dm_haptics_android_device(device);''')
        data=change(data,'settings_load(); dm_haptics_android_start','''const char *mapping=getenv("SIGNALLESS_PAD");
    if(mapping && strlen(mapping)==19 && strspn(mapping,"0123456789abcdefx")==19 &&
            strspn(mapping+16,"01")==3)signalless_map=strdup(mapping);
    const char *mask=getenv("SIGNALLESS_TOGGLES");
    signalless_mask=mask ? strtoul(mask,NULL,10)&4095u : 0;
    LOG("[Signalles] controller %s, touch toggles %#x",signalless_map?"custom":"default",(unsigned)signalless_mask);
    settings_load(); dm_haptics_android_start''')
    if name=='dm/android/gfx_vk_present.c':
        data=change(data,'C_WHITE[4] = {255, 255, 255, 255}, C_ACCENT[4] = {255, 60, 142, 255}, C_HOT[4] = {255, 64, 48, 255}',
            'C_WHITE[4] = {255, 248, 237, 255}, C_ACCENT[4] = {249, 98, 65, 255}, C_HOT[4] = {249, 98, 65, 255}, C_INK[4] = {10, 9, 9, 255}, C_VALUE[4] = {118, 200, 214, 255}')
        data=change(data,'C_BG[4] = {14, 14, 20, 236}, C_LINE[4] = {255, 255, 255, 40}, C_HI[4] = {255, 255, 255, 34}, C_DIM[4] = {200, 200, 210, 255}, C_OFF[4] = {80, 80, 92, 255}',
            'C_BG[4] = {10, 9, 9, 245}, C_LINE[4] = {249, 98, 65, 115}, C_HI[4] = {255, 248, 237, 27}, C_DIM[4] = {249, 98, 65, 255}, C_OFF[4] = {53, 45, 43, 255}')
        start=data.index(b'if (it == OVM_TAB) {   // the tabs:')
        end=data.index(b'int count = ov_menu_body_count',start)
        scope=data[start:end].replace(b'th / 2, C_OFF);',b'1, C_ACCENT);',1).replace(b'th / 2, C_ACCENT);',b'1, C_WHITE);',1)
        scope=scope.replace(b'k == tab ? C_WHITE : C_DIM',b'C_INK').replace(b'k == cur ? C_WHITE : C_DIM',b'k == cur ? C_INK : C_VALUE').replace(b'on ? C_WHITE : C_DIM',b'on ? C_VALUE : C_WHITE')
        data=data[:start]+scope+data[end:]
        data=change(data,'int use720 = fit && !mikux_fallback && wh > 720 && ww * 9 >= wh * 16',
            '''static int handheld,goal;
    extern int dm_opmode(void);
    if(!handheld){
        const char *height=getenv("SIGNALLESS_HEIGHT");
        handheld=height ? atoi(height) : 720;
        if(handheld!=540 && handheld!=450 && handheld!=360)handheld=720;
    }
    // Docked, the game draws 1920x1080 itself. The pause menu can change the mode during play.
    int want_goal=dm_opmode()==1 ? 1080 : handheld;
    if(goal!=want_goal){ if(goal)swap_destroy(); goal=want_goal; }
    // Preserve the full logical display and the game's own attachments. Only
    // change the final color target, and never request a larger surface.
    int wide=ww*9>=wh*16;
    uint32_t targetW=wide && wh>0 ? (uint32_t)(((int64_t)ww*goal/2+wh/2)/wh)*2 : (uint32_t)goal*16/9;
    uint32_t targetH=wide || ww<=0 ? (uint32_t)goal : (uint32_t)(((int64_t)wh*targetW/2+ww/2)/ww)*2;
    int use720 = fit && !mikux_fallback && ww>0 && wh>0 && targetW<=(uint32_t)ww && targetH<(uint32_t)wh''')
        start=data.index(b'        uint32_t width = ((uint32_t)ww * 360')
        end=data.index(b'    uint32_t n = caps.minImageCount',start)
        data=data[:start]+b'''        if (targetW>=caps.minImageExtent.width && targetW<=caps.maxImageExtent.width &&
            targetH>=caps.minImageExtent.height && targetH<=caps.maxImageExtent.height) {
            g_sext=(VkExtent2D){targetW,targetH};
            VKLOG("[Signalles] output height %dp, surface %ux%u",goal,targetW,targetH);
        } else {
            mikux_sized=0;
            mikux_fallback=1;
        }
    }
'''+data[end:]
        start=data.index(b'    if (mikux_output && r)')
        end=data.index(b'    if (mikux_sized && r)',start)
        data=data[:start]+data[end:]
        data=data.replace(b'720p presentation unavailable',b'requested output unavailable')
    return data
