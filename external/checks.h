#pragma once
// Tests never enumerate, open or capture other windows. All targets belong to this process.
static void require(bool ok, const wchar_t* why) {
    if(!ok) throw hresult_error(E_FAIL,why);
}

static std::vector<UINT> pixels(Gpu& gpu, const Texture& t) {
    D3D11_TEXTURE2D_DESC d{};
    t.data->GetDesc(&d);
    d.BindFlags=d.MiscFlags=0;
    d.Usage=D3D11_USAGE_STAGING;
    d.CPUAccessFlags=D3D11_CPU_ACCESS_READ;
    d.MipLevels=1;
    com_ptr<ID3D11Texture2D> staging;
    check_hresult(gpu.device->CreateTexture2D(&d,nullptr,staging.put()));
    gpu.ctx->CopySubresourceRegion(staging.get(),0,0,0,0,t.data.get(),0,nullptr);
    D3D11_MAPPED_SUBRESOURCE map{};
    check_hresult(gpu.ctx->Map(staging.get(),0,D3D11_MAP_READ,0,&map));
    std::vector<UINT> data(d.Width*d.Height);
    for(UINT y=0;y<d.Height;++y)
        memcpy(data.data()+y*d.Width,static_cast<BYTE*>(map.pData)+y*map.RowPitch,4*d.Width);
    gpu.ctx->Unmap(staging.get(),0);
    return data;
}

static bool untilFrame(Capture& capture, Gpu& gpu) {
    ULONGLONG end=GetTickCount64()+2000;
    while(GetTickCount64()<end) {
        MSG msg{};
        while(PeekMessageW(&msg,nullptr,0,0,PM_REMOVE)) DispatchMessageW(&msg);
        if(capture.read(gpu)) return true;
        WaitForSingleObject(capture.signal->get(),15);
    }
    return false;
}

static void testCapture(Gpu& gpu) {
    int left=64, top=64;
    Window source(false,left,top,256,160);
    require(!runeLite(source.handle),L"Source validation failed");
    check_bool(SetWindowPos(source.handle,HWND_BOTTOM,left,top,256,160,SWP_NOACTIVATE|SWP_SHOWWINDOW));
    UpdateWindow(source.handle);
    auto paint=[&]() {
        auto dc=GetDC(source.handle);
        RECT rect{0,0,256,160};
        auto brush=CreateSolidBrush(RGB(27,170,73));
        FillRect(dc,&rect,brush);
        GdiFlush();
        DeleteObject(brush);
        ReleaseDC(source.handle,dc);
    };
    paint();
    check_hresult(DwmFlush());
    puts("Starting isolated capture");
    Capture capture(gpu,source.handle);
    require(!capture.session.IsBorderRequired(),L"Unexpected capture border");
    puts("Borderless session active");
    std::vector<UINT> input;
    for(int i=0;i<8;++i) {
        paint();
        check_hresult(DwmFlush());
        require(untilFrame(capture,gpu),L"No WGC frame from synthetic window");
        input=pixels(gpu,gpu.newer);
        if(input[input.size()/2+50]&0xffffff) break;
    }
    UINT sample=input[input.size()/2+50]&0xffffff;
    printf("Window capture %ux%u RGB %06x\n",gpu.w,gpu.h,sample);
    require(sample==0x1baa49,L"Unexpected synthetic capture color");
    Window overlay(true,left,top,capture.width,capture.height);
    require(!(GetWindowLongPtrW(overlay.handle,GWL_EXSTYLE)&WS_EX_TOPMOST),L"Unexpected topmost overlay");
    Display display(gpu,overlay.handle);
    require(WaitForSingleObject(display.ready.get(),1000)==WAIT_OBJECT_0,L"No initial presentation slot");
    check_bool(SetWindowPos(overlay.handle,HWND_BOTTOM,left,top,capture.width,capture.height,SWP_NOACTIVATE|SWP_SHOWWINDOW));
    gpu.draw(display.view.get(),1,0);
    check_hresult(display.chain->Present(1,0));
    check_hresult(DwmFlush());
    require(SendMessageW(overlay.handle,WM_NCHITTEST,0,0)==HTTRANSPARENT,L"Nontransparent hit test");
    require(GetForegroundWindow()!=overlay.handle,L"Overlay stole focus");
    require(GetForegroundWindow()!=source.handle,L"Test source stole focus");
    printf("DirectComposition target created, Present accepted, no focus, hit test transparent\n");
    Gpu verifier;
    Capture readback(verifier,overlay.handle);
    require(untilFrame(readback,verifier),L"Could not verify composed test output");
    auto composed=pixels(verifier,verifier.newer);
    printf("Composed surface RGB %06x, corner %06x\n",composed[composed.size()/2+50]&0xffffff,composed[0]&0xffffff);
    require((composed[composed.size()/2+50]&0xffffff)==sample,L"Composed output missing");
    require((composed[0]&0xffffff)==(input[0]&0xffffff),L"Unexpected status banner");

    // Capture the actual composed images, not just the shader's offscreen output.
    auto upload=[&](Texture& t,int shift) {
        for(UINT y=0;y<gpu.h;++y) for(UINT x=0;x<gpu.w;++x) {
            int n=int(120+60*sin((int(x)-shift)*.08)+38*cos(.08*y+.22*(int(x)-shift)));
            input[y*gpu.w+x]=0xff000000u|UINT(n)*0x10101u;
        }
        gpu.ctx->UpdateSubresource(t.data.get(),0,nullptr,input.data(),4*gpu.w,0);
        gpu.ctx->GenerateMips(t.srv.get());
    };
    upload(gpu.older,0);
    upload(gpu.newer,12);
    gpu.estimateMotion();
    Texture expected=gpu.texture(gpu.w,gpu.h);
    for(int limit : {4,6,8}) for(int i=1;i<=limit;++i) {
        require(WaitForSingleObject(display.ready.get(),1000)==WAIT_OBJECT_0,L"Presentation stalled");
        gpu.draw(expected.rtv.get(),float(i)/limit,0);
        auto reference=pixels(gpu,expected);
        require(reference!=composed,L"Same generated image twice");
        gpu.draw(display.view.get(),float(i)/limit,0);
        check_hresult(display.chain->Present(1,0));
        check_hresult(DwmFlush());
        for(int tries=0;tries<6;++tries) {
            require(untilFrame(readback,verifier),L"Readback timed out");
            composed=pixels(verifier,verifier.newer);
            if(composed==reference) break;
        }
        require(composed==reference,L"Composed intermediate image mismatch");
        printf("Composed frame %d/%d matched, center %06x\n",i,limit,composed[gpu.w*gpu.h/2+gpu.w/2]&0xffffff);
    }
}

static void testBackground() {
    // Both synthetic windows are at the bottom. A third, processed surface must
    // stay between them without ever activating or painting over the cover.
    Window cover(false,80,80,256,160), source(false,64,64,256,160);
    constexpr UINT flags=SWP_NOACTIVATE|SWP_SHOWWINDOW|SWP_NOSIZE;
    check_bool(SetWindowPos(cover.handle,HWND_BOTTOM,80,80,0,0,flags));
    check_bool(SetWindowPos(source.handle,HWND_BOTTOM,64,64,0,0,flags));
    require(visibleSource(source.handle) && GetForegroundWindow()!=source.handle,L"Test needs an unfocused source");
    Session session(source.handle);
    Control control;
    control.enabled=control.loggedIn=true;
    control.factor=8;
    control.adaptive=false;
    auto pump=[&](int count) {
        ULONGLONG deadline=GetTickCount64()+2500;
        for(int i=0;session.presented<count && GetTickCount64()<deadline;++i) {
            MSG msg{};
            while(PeekMessageW(&msg,nullptr,0,0,PM_REMOVE)) DispatchMessageW(&msg);
            auto dc=GetDC(source.handle);
            RECT rect{0,0,256,160};
            FillRect(dc,&rect,GetSysColorBrush((i&1)?COLOR_WINDOW:COLOR_3DSHADOW));
            GdiFlush();
            ReleaseDC(source.handle,dc);
            check_hresult(DwmFlush());
            session.tick(control);
        }
        require(session.presented>=count,L"Background output stopped");
    };
    pump(9);
    HWND surface=session.window.handle;
    require(session.generated==7 && !session.capture.session.IsBorderRequired(),L"Unfocused interpolation failed");
    require(GetWindow(source.handle,GW_HWNDPREV)==surface && GetWindow(surface,GW_HWNDPREV)==cover.handle,
        L"Surface not below covering window");
    check_bool(SetWindowPos(cover.handle,surface,80,80,0,0,flags));
    check_bool(SetWindowPos(source.handle,HWND_BOTTOM,96,96,0,0,flags));
    pump(11);
    RECT area=bounds(surface);
    require(area.left==96 && area.top==96 && GetWindow(source.handle,GW_HWNDPREV)==surface &&
        GetWindow(surface,GW_HWNDPREV)==cover.handle,L"Background position or stacking mismatch");
    require(GetForegroundWindow()!=surface && GetForegroundWindow()!=source.handle &&
        GetForegroundWindow()!=cover.handle,L"Focus changed");
    ShowWindow(source.handle,SW_HIDE);
    require(!placeSurface(surface,source.handle,256,160) && !IsWindowVisible(surface),L"Hidden source still visible");
    printf("Background: %d presents, %d generated; borderless, no focus, z-order, move and hide OK\n",
        session.presented,session.generated);
}

static int test() {
    Schedule schedule;
    require(schedule.count(4,1./60,240,false)==1,L"History not reset");
    require(schedule.count(4,1./60,240,true)==4,L"4x");
    require(schedule.count(2,1./60,240,true)==2,L"2x");
    require(schedule.count(3,1./60,240,true)==3,L"3x");
    require(schedule.count(4,1./150,239,true,false)==4,L"Fixed 4x");
    require(schedule.count(8,1./30,240,true)==8,L"8x");
    require(schedule.count(6,1./40,240,true)==6,L"6x");
    require(schedule.count(8,1./60,240,true)==4,L"8x adaptive cap");
    require(schedule.count(8,1./60,240,true,false)==8,L"Fixed 8x");
    Control control;
    const BYTE valid[]={1,55,8,72}, invalid[]={1,0,9,100};
    require(control.apply(valid) && control.enabled && control.adaptive && control.loggedIn &&
        control.split && control.factor==8 && std::abs(control.amount()-.72f)<.001f,L"Control packet");
    require(!control.apply(invalid),L"Invalid packet");
    control.factor=4;
    require(control.outputFps(240,180,1000)==240 && control.outputFps(150,30,1250)==120,L"Measured output");
    require(control.outputFps(60,0,1000)==0,L"No synthetic frames");
    control.factor=1;
    control.strength=0;
    require(!control.capturing(),L"Idle capture");
    int sum=0;
    for(int i=0;i<150;++i) sum+=schedule.count(4,1./150,239,true);
    require(sum==239,L"Fractional frame rate");
    puts("Scheduler: 30/40/60 to 240, 60 to 120, 150 to 239 OK");
    Gpu gpu;
    gpu.resize(512,256);
    auto sample=[](double x,int y) {
        double n=120+58*sin(x*.071)+38*cos(.023*x+.052*y)+22*sin(.23*x+.17*y);
        return 0xff000000u|UINT(n)*0x10101u;
    };
    auto frame=[&](double shift) {
        std::vector<UINT> data(gpu.w*gpu.h);
        for(UINT y=0;y<gpu.h;++y)
            for(UINT x=0;x<gpu.w;++x) data[y*gpu.w+x]=sample(int(x)-shift,y);
        return data;
    };
    auto a=frame(0),b=frame(16);
    gpu.ctx->UpdateSubresource(gpu.older.data.get(),0,nullptr,a.data(),gpu.w*4,0);
    gpu.ctx->UpdateSubresource(gpu.newer.data.get(),0,nullptr,b.data(),gpu.w*4,0);
    gpu.ctx->GenerateMips(gpu.older.srv.get());
    gpu.ctx->GenerateMips(gpu.newer.srv.get());
    gpu.estimateMotion();
    Texture out=gpu.texture(gpu.w,gpu.h);
    for(int limit : {4,6,8}) for(int i=1;i<=limit;++i) {
        gpu.draw(out.rtv.get(),float(i)/limit,0);
        auto actual=pixels(gpu,out);
        auto expected=frame(i*16./limit);
        double err=0, nearest=0;
        int n=0;
        for(UINT y=32;y<gpu.h-32;y++) for(UINT x=64;x<gpu.w-64;x++) {
            int k=y*gpu.w+x;
            int goal=expected[k]&255;
            err+=abs(int(actual[k]&255)-goal);
            nearest+=abs(int((i*2<limit?a:b)[k]&255)-goal);
            ++n;
        }
        printf("phase %d/%d: mean error %.3f vs %.3f repeating nearest real frame\n",i,limit,err/n,nearest/n);
        if(i<limit) require(err<nearest && actual!=a && actual!=b,L"Motion validation failed");
        else require(actual==b,L"Real frame mismatch");
    }
    gpu.draw(out.rtv.get(),1,1);
    require(pixels(gpu,out)!=b,L"Neural filter produced no change");
    gpu.draw(out.rtv.get(),1,.65f,false,true);
    auto split=pixels(gpu,out);
    int changed=0;
    for(UINT i=0;i<split.size();++i) {
        if(i%gpu.w<gpu.w/2) require(split[i]==b[i],L"Split left side changed");
        else if(split[i]!=b[i]) ++changed;
    }
    require(changed>0,L"Split right side unchanged");
    puts("Local neural filter and split OK");
    require(allowBorderless(true),L"No borderless consent for self-test");
    testCapture(gpu);
    testBackground();
    puts("SELF-TEST PASSED");
    return 0;
}
