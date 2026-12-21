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
    SetWindowPos(overlay.handle,HWND_NOTOPMOST,0,0,0,0,SWP_NOACTIVATE|SWP_NOMOVE|SWP_NOSIZE);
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
    for(int i=1;i<=4;++i) {
        require(WaitForSingleObject(display.ready.get(),1000)==WAIT_OBJECT_0,L"Presentation stalled");
        gpu.draw(expected.rtv.get(),i*.25f,0);
        auto reference=pixels(gpu,expected);
        require(reference!=composed,L"Same generated image twice");
        gpu.draw(display.view.get(),i*.25f,0);
        check_hresult(display.chain->Present(1,0));
        check_hresult(DwmFlush());
        for(int tries=0;tries<6;++tries) {
            require(untilFrame(readback,verifier),L"Readback timed out");
            composed=pixels(verifier,verifier.newer);
            if(composed==reference) break;
        }
        require(composed==reference,L"Composed intermediate image mismatch");
        printf("Composed frame %d/4 matched, center %06x\n",i,composed[gpu.w*gpu.h/2+gpu.w/2]&0xffffff);
    }
}

static int test() {
    Schedule schedule;
    require(schedule.count(4,1./60,240,false)==1,L"History not reset");
    require(schedule.count(4,1./60,240,true)==4,L"4x");
    require(schedule.count(2,1./60,240,true)==2,L"2x");
    require(schedule.count(3,1./60,240,true)==3,L"3x");
    require(schedule.count(4,1./150,239,true,false)==4,L"Fixed 4x");
    Control control;
    const BYTE valid[]={1,63,3,72}, invalid[]={1,8,5,100};
    require(control.apply(valid) && control.enabled && control.adaptive && control.loggedIn &&
        control.split && control.hud && control.factor==3 && std::abs(control.amount()-.72f)<.001f,L"Control packet");
    require(!control.apply(invalid),L"Invalid packet");
    control.factor=4;
    require(control.outputFps(240,180,1000)==240 && control.outputFps(150,30,1250)==120,L"Measured output");
    require(control.outputFps(60,0,1000)==0,L"No synthetic frames");
    control.hud=false;
    require(control.outputFps(240,180,1000)==0,L"Hidden counter");
    control.factor=1;
    control.strength=0;
    require(!control.capturing(),L"Idle capture");
    int sum=0;
    for(int i=0;i<150;++i) sum+=schedule.count(4,1./150,239,true);
    require(sum==239,L"Fractional frame rate");
    puts("Scheduler: 60 to 240, 60 to 120, 150 to 239 OK");
    Gpu gpu;
    gpu.resize(512,256);
    auto sample=[](int x,int y) {
        double n=120+58*sin(x*.071)+38*cos(.023*x+.052*y)+22*sin(.23*x+.17*y);
        return 0xff000000u|UINT(n)*0x10101u;
    };
    auto frame=[&](int shift) {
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
    for(int i=1;i<=4;++i) {
        gpu.draw(out.rtv.get(),i*.25f,0);
        auto actual=pixels(gpu,out);
        auto expected=frame(i*4);
        double err=0, nearest=0;
        int n=0;
        for(UINT y=32;y<gpu.h-32;y++) for(UINT x=64;x<gpu.w-64;x++) {
            int k=y*gpu.w+x;
            int goal=expected[k]&255;
            err+=abs(int(actual[k]&255)-goal);
            nearest+=abs(int((i<2?a:b)[k]&255)-goal);
            ++n;
        }
        printf("phase %d/4: mean error %.3f vs %.3f repeating nearest real frame\n",i,err/n,nearest/n);
        if(i<4) require(err<nearest && actual!=a && actual!=b,L"Motion validation failed");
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
    testCapture(gpu);
    puts("SELF-TEST PASSED");
    return 0;
}
