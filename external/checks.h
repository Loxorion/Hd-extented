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
    require(session.timing.ageCount>0 && session.timing.samples>0,L"Timing samples missing");
    printf("WGC background test, mean capture to Present %.2f ms, P95 interval %.2f ms\n",
        session.timing.meanAgeUs()/1000.,session.timing.p95us()/1000.);
    ShowWindow(source.handle,SW_HIDE);
    require(!placeSurface(surface,source.handle,256,160) && !IsWindowVisible(surface),L"Hidden source still visible");
    printf("Background: %d presents, %d generated; borderless, no focus, z-order, move and hide OK\n",
        session.presented,session.generated);
}

// Time complete 4x batches with GPU timestamps, excluding capture and scanout.
// Alternate neural off/on so both modes see comparable clock and load changes.
static void test4k(Gpu& gpu) {
    gpu.resize(3840,2160);
    auto target=gpu.texture(gpu.w,gpu.h);
    std::vector<UINT> pattern(gpu.w*gpu.h);
    for(int i=0;i<2;++i) {
        for(UINT y=0;y<gpu.h;++y) for(UINT x=0;x<gpu.w;++x) {
            UINT u=x+16*i;
            UINT v=(u*3+y*2+((u/32)^(y/48))*7)&255;
            pattern[y*gpu.w+x]=0xff000000u | v*0x10101u;
        }
        gpu.ctx->UpdateSubresource((i?gpu.newer:gpu.older).data.get(),0,nullptr,pattern.data(),4*gpu.w,0);
    }
    MaskPacket mask{2,0,0,65535,65535};
    for(auto& row : mask.rows) row[3]=0xffff0000;
    RECT rect{0,0,3840,2160};
    gpu.protect(mask,rect,rect);
    auto query=[&](D3D11_QUERY type) {
        com_ptr<ID3D11Query> q;
        D3D11_QUERY_DESC desc{type,0};
        check_hresult(gpu.device->CreateQuery(&desc,q.put()));
        return q;
    };
    auto clock=query(D3D11_QUERY_TIMESTAMP_DISJOINT);
    auto first=query(D3D11_QUERY_TIMESTAMP), last=query(D3D11_QUERY_TIMESTAMP);
    auto read=[&](ID3D11Query* q,auto& result) {
        auto start=now100ns();
        HRESULT hr;
        while((hr=gpu.ctx->GetData(q,&result,sizeof result,0))==S_FALSE) {
            require(now100ns()-start<30000000,L"GPU benchmark timeout");
            SwitchToThread();
        }
        check_hresult(hr);
    };
    std::vector<double> samples[2];
    for(int i=-24;i<42;++i) {
        int mode=(i+24)%2;
        if(!mode) std::swap(gpu.older,gpu.newer);
        gpu.newer.needsMips=true;
        gpu.ctx->Begin(clock.get());
        gpu.ctx->End(first.get());
        gpu.estimateMotion();
        for(int slot=1;slot<=4;slot++) gpu.draw(target.rtv.get(),slot/4.f,mode?.65f:0.f);
        gpu.ctx->End(last.get());
        gpu.ctx->End(clock.get());
        gpu.ctx->Flush();
        D3D11_QUERY_DATA_TIMESTAMP_DISJOINT freq{};
        read(clock.get(),freq);
        UINT64 begin=0,end=0;
        read(first.get(),begin);
        read(last.get(),end);
        if(i>=0 && !freq.Disjoint && freq.Frequency && end>begin)
            samples[mode].push_back((end-begin)*1000./freq.Frequency);
    }
    for(int mode=0;mode<2;++mode) {
        auto& ms=samples[mode];
        require(ms.size()>=10,L"Too few valid GPU timestamps");
        std::sort(ms.begin(),ms.end());
        printf("4K synthetic 4x GPU batch, neural %d%%: median %.2f ms, P95 %.2f ms (%zu batches)\n",
            mode?65:0,ms[ms.size()/2],ms[(95*ms.size()-1)/100],ms.size());
    }
}

// Moving textured terrain, thin rails, dark trunks and a stationary foreground.
// Each intermediate position is analytically known, including newly revealed sky.
static void testScrolling(Gpu& gpu) {
    constexpr int w=640,h=352;
    gpu.resize(w,h);
    Texture out=gpu.texture(w,h);
    auto landscape=[](int dx,int dy) {
        std::vector<UINT> data(w*h);
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
            int u=x-dx+200,v=y-dy+200;
            int trunk=(u+v/17)%89;
            int fleck=((u*37+v*11)^(u*7-v*29))&31;
            int value=140+int(19*sin(.075*u+.015*v)+17*cos(.093*v))+fleck;
            if(trunk<7 || (v%61<3 && (u/96)%3!=1)) value=27+fleck/2;
            if(trunk==7 || v%61==3) value=235;
            if(x>=296 && x<344 && y>=122 && y<236) value=45;
            data[y*w+x]=0xff000000u|UINT(value)*0x10101u;
        }
        return data;
    };
    for(auto [dx,dy] : {std::pair{16,8},std::pair{-8,0},std::pair{0,-16},std::pair{24,-8}}) {
        auto a=landscape(0,0), b=landscape(dx,dy);
        gpu.ctx->UpdateSubresource(gpu.older.data.get(),0,nullptr,a.data(),w*4,0);
        gpu.ctx->UpdateSubresource(gpu.newer.data.get(),0,nullptr,b.data(),w*4,0);
        gpu.older.needsMips=gpu.newer.needsMips=true;
        gpu.estimateMotion();
        for(float detail : {0.f,.65f}) {
            int oldEdges=0, ghosts=0, count=0, stuck=0;
            double error=0;
            for(int i=1;i<4;i++) {
                gpu.draw(out.rtv.get(),i/4.f,detail);
                auto actual=pixels(gpu,out), goal=landscape(dx*i/4,dy*i/4);
                for(int y=48;y<h-48;y++) for(int x=64;x<w-64;x++) {
                    int k=y*w+x;
                    int expected=goal[k]&255, value=actual[k]&255;
                    if((a[k]&255)<60 && (b[k]&255)>110 && expected>110) {
                        ++oldEdges;
                        if(expected-value>45) ++ghosts;
                    }
                    if(x>=304 && x<336 && y>=130 && y<228 && value!=45) ++stuck;
                    error+=abs(expected-value);
                    ++count;
                }
            }
            printf("Scroll %d,%d neural %.0f%%: trails %d/%d, mean error %.3f, static changes %d\n",
                dx,dy,detail*100,ghosts,oldEdges,error/count,stuck);
            require(oldEdges>1000 && ghosts*100<oldEdges,L"Trailing scenery at old edges");
            require(stuck==0,L"Stationary foreground moved");
            require(error/count<(detail>0?9.:4.),L"Camera pan lost intermediate positions");
        }
    }
}

static float halfValue(unsigned short value) {
    int exponent=(value>>10)&31;
    float mantissa=float(value&1023)/1024.f;
    float result=exponent ? std::ldexp(1.f+mantissa,exponent-15) : std::ldexp(mantissa,-14);
    return (value&0x8000)?-result:result;
}

static float firstFloat(Gpu& gpu,const Texture& image) {
    D3D11_TEXTURE2D_DESC d{};
    image.data->GetDesc(&d);
    d.Usage=D3D11_USAGE_STAGING;
    d.BindFlags=0; d.CPUAccessFlags=D3D11_CPU_ACCESS_READ; d.MiscFlags=0;
    com_ptr<ID3D11Texture2D> staged;
    check_hresult(gpu.device->CreateTexture2D(&d,nullptr,staged.put()));
    gpu.ctx->CopyResource(staged.get(),image.data.get());
    D3D11_MAPPED_SUBRESOURCE map{};
    check_hresult(gpu.ctx->Map(staged.get(),0,D3D11_MAP_READ,0,&map));
    float result=halfValue(*static_cast<const unsigned short*>(map.pData));
    gpu.ctx->Unmap(staged.get(),0);
    return result;
}

static void testColorOutput(Gpu& gpu) {
    gpu.resize(128,128,true);
    gpu.whiteScale=2.5f;
    gpu.peakScale=10.f;
    // True FP16 capture values are linear scRGB. A very bright source must
    // retain highlight ordering after the HDR-to-SDR shoulder.
    const float bright[]={5.f,5.f,5.f,1.f};
    gpu.ctx->ClearRenderTargetView(gpu.floatInput.rtv.get(),bright);
    gpu.convertCapture(2);
    auto upper=pixels(gpu,gpu.newer)[0]&255;
    const float white[]={2.5f,2.5f,2.5f,1.f};
    gpu.ctx->ClearRenderTargetView(gpu.floatInput.rtv.get(),white);
    gpu.convertCapture(2);
    auto reference=pixels(gpu,gpu.newer)[0]&255;
    require(upper>reference && upper<=255,L"HDR tone mapping clipped highlights");
    // SDR-to-HDR output must actually exceed the Windows SDR reference white.
    gpu.convertCapture(1);
    auto normalized=pixels(gpu,gpu.newer)[0]&255;
    require(normalized==255,L"SDR white normalization");
    Texture hdr=gpu.texture(128,128,DXGI_FORMAT_R16G16B16A16_FLOAT);
    gpu.hdrOutput=true;
    gpu.draw(hdr.rtv.get(),1.f,0.f);
    float expanded=firstFloat(gpu,hdr);
    require(expanded>gpu.whiteScale && expanded<=gpu.peakScale,L"HDR output has no expanded range");
    gpu.draw(hdr.rtv.get(),1.f,0.f,true);
    float compare=firstFloat(gpu,hdr);
    require(std::abs(compare-gpu.whiteScale)<.02f,L"Comparison white changed");
    printf("HDR FP16: SDR reference %.2f scRGB, expanded %.2f scRGB; SDR mapping %u -> %u\n",
        compare,expanded,reference,upper);
    gpu.hdrOutput=false;
    gpu.whiteScale=gpu.peakScale=1.f;
    Window probe(true,0,0,128,128);
    auto info=monitorColor(probe.handle);
    if(info.hdr) {
        Display surface(gpu,probe.handle,true);
        printf("Monitor HDR active, scRGB composition %s, white %.2f, peak %.2f\n",
            surface.hdr?"supported":"unavailable",info.white,info.peak);
    } else puts("Monitor HDR inactive: verified FP16 conversion offscreen only");
}

static int test() {
    Timing timing;
    for(int i=1;i<=101;i++) timing.record(i*41670-20000,i*41670);
    require(timing.meanAgeUs()==2000 && timing.p95us()==4167,L"Timing conversion");
    timing.report(75);
    winrt::handle incoming(CreateEventW(nullptr,FALSE,FALSE,nullptr));
    require(Schedule::expired(1,8,true,incoming.get())==0,L"No new capture");
    SetEvent(incoming.get());
    require(Schedule::expired(1,8,false,incoming.get())==0,L"Fixed schedule changed");
    require(Schedule::expired(7,8,true,incoming.get())==0,L"Skipped real image");
    require(Schedule::expired(1,8,true,incoming.get())==6,L"Stale intermediates");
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
    const BYTE hdr[]={1,65|16,1,0}, sdr[]={1,129|16,1,0}, badColor[]={1,193|16,1,0};
    require(control.apply(hdr) && control.capturing() && control.colorMode==1,L"HDR mode without frame generation");
    require(control.apply(sdr) && control.capturing() && control.colorMode==2,L"SDR mode without frame generation");
    require(!control.apply(badColor),L"Invalid color mode");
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
    gpu.draw(out.rtv.get(),1,.65f,true);
    auto split=pixels(gpu,out);
    int changed=0;
    for(UINT i=0;i<split.size();++i) {
        if(i%gpu.w<gpu.w/2) require(split[i]==b[i],L"Split left side changed");
        else if(split[i]!=b[i]) ++changed;
    }
    require(changed>0,L"Split right side unchanged");
    puts("Local neural filter and split OK");
    // Test the same packed, nonzero-offset canvas and mask used over the DEV.
    MaskPacket mask{2,8192,0,57343,65535};
    for(auto& row : mask.rows) row[2]=0xFFFFFFFF;
    RECT frameRect{10,10,522,266};
    gpu.protect(mask,frameRect,frameRect);
    gpu.estimateMotion();
    gpu.draw(out.rtv.get(),.25f,1);
    auto protectedFrame=pixels(gpu,out);
    int activeScene=0, protectedCount=0;
    for(UINT i=0;i<b.size();++i) {
        UINT x=i%gpu.w;
        if(x<64 || x>=448 || (x>=256 && x<352)) {
            require(protectedFrame[i]==b[i],L"UI color or position changed");
            ++protectedCount;
        } else if(protectedFrame[i]!=b[i]) ++activeScene;
    }
    require(activeScene>10000,L"Scene interpolation was disabled by UI mask");
    printf("UI protected: %d exact pixels, %d scene pixels changed\n",protectedCount,activeScene);
    // No old-frame ghosting at an abrupt cut.
    const float black[]={0,0,0,1}, white[]={1,1,1,1};
    gpu.ctx->ClearRenderTargetView(gpu.older.rtv.get(),black);
    gpu.ctx->ClearRenderTargetView(gpu.newer.rtv.get(),white);
    gpu.older.needsMips=gpu.newer.needsMips=true;
    gpu.estimateMotion();
    gpu.draw(out.rtv.get(),.125f,0);
    for(UINT p : pixels(gpu,out)) require(p==0xffffffff,L"Stale image on hard cut");
    puts("Hard cut at phase 1/8 OK");
    require(allowBorderless(true),L"No borderless consent for self-test");
    testScrolling(gpu);
    testColorOutput(gpu);
    test4k(gpu);
    testCapture(gpu);
    testBackground();
    puts("SELF-TEST PASSED");
    return 0;
}
