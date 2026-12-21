#include <windows.h>
#include <dwmapi.h>
#include <winrt/base.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Graphics.Capture.h>
#include <winrt/Windows.Security.Authorization.AppCapabilityAccess.h>
#include <winrt/Windows.Graphics.DirectX.Direct3D11.h>
#include <windows.graphics.capture.interop.h>
#include <windows.graphics.directx.direct3d11.interop.h>
#include <cstdio>
#include <cmath>
#include <algorithm>
#include <memory>
#include <vector>
#include <string>
#include "gpu.h"

using namespace winrt::Windows::Graphics::Capture;
using namespace winrt::Windows::Graphics::DirectX;
using winrt::hresult_error;
using winrt::check_pointer;
using winrt::get_activation_factory;

using namespace winrt::Windows::Security::Authorization::AppCapabilityAccess;

// The synthetic check must never display a consent prompt during gameplay.
static bool allowBorderless(bool testing) {
    try {
        if(testing) {
            auto status=AppCapability::Create(L"graphicsCaptureWithoutBorder").CheckAccess();
            printf("Borderless capability check: %d\n",int(status));
            if(status!=AppCapabilityAccessStatus::Allowed) return false;
        }
        auto access=GraphicsCaptureAccess::RequestAccessAsync(GraphicsCaptureAccessKind::Borderless).get();
        printf("Borderless permission: %d\n",int(access));
        return access==AppCapabilityAccessStatus::Allowed;
    } catch(const hresult_error& error) {
        printf("Borderless permission error: %08x\n",unsigned(error.code().value));
        return false;
    }
}

struct ColorInfo {
    HMONITOR monitor{};
    bool hdr=false;
    float white=1.f, peak=1.f;
};

static float sdrWhite(HMONITOR monitor) {
    MONITORINFOEXW mi{};
    mi.cbSize=sizeof mi;
    if(!GetMonitorInfoW(monitor,&mi)) return 1.f;
    UINT32 pathCount=0,modeCount=0;
    if(GetDisplayConfigBufferSizes(QDC_ONLY_ACTIVE_PATHS,&pathCount,&modeCount)!=ERROR_SUCCESS) return 1.f;
    std::vector<DISPLAYCONFIG_PATH_INFO> paths(pathCount);
    std::vector<DISPLAYCONFIG_MODE_INFO> modes(modeCount);
    if(QueryDisplayConfig(QDC_ONLY_ACTIVE_PATHS,&pathCount,paths.data(),&modeCount,modes.data(),nullptr)!=ERROR_SUCCESS) return 1.f;
    for(UINT32 i=0;i<pathCount;i++) {
        DISPLAYCONFIG_SOURCE_DEVICE_NAME name{};
        name.header.type=DISPLAYCONFIG_DEVICE_INFO_GET_SOURCE_NAME;
        name.header.size=sizeof name;
        name.header.adapterId=paths[i].sourceInfo.adapterId;
        name.header.id=paths[i].sourceInfo.id;
        if(DisplayConfigGetDeviceInfo(&name.header)!=ERROR_SUCCESS || _wcsicmp(name.viewGdiDeviceName,mi.szDevice)) continue;
        DISPLAYCONFIG_SDR_WHITE_LEVEL level{};
        level.header.type=DISPLAYCONFIG_DEVICE_INFO_GET_SDR_WHITE_LEVEL;
        level.header.size=sizeof level;
        level.header.adapterId=paths[i].targetInfo.adapterId;
        level.header.id=paths[i].targetInfo.id;
        if(DisplayConfigGetDeviceInfo(&level.header)==ERROR_SUCCESS)
            return std::clamp(level.SDRWhiteLevel/1000.f,1.f,6.f);
    }
    return 1.f;
}

static ColorInfo monitorColor(HWND source) {
    ColorInfo info{};
    info.monitor=MonitorFromWindow(source,MONITOR_DEFAULTTONEAREST);
    com_ptr<IDXGIFactory1> factory;
    if(FAILED(CreateDXGIFactory1(__uuidof(IDXGIFactory1),factory.put_void()))) return info;
    for(UINT a=0;;a++) {
        com_ptr<IDXGIAdapter1> adapter;
        if(factory->EnumAdapters1(a,adapter.put())!=S_OK) break;
        for(UINT o=0;;o++) {
            com_ptr<IDXGIOutput> output;
            if(adapter->EnumOutputs(o,output.put())!=S_OK) break;
            DXGI_OUTPUT_DESC desc{};
            if(FAILED(output->GetDesc(&desc)) || desc.Monitor!=info.monitor) continue;
            auto advanced=output.try_as<IDXGIOutput6>();
            DXGI_OUTPUT_DESC1 color{};
            if(advanced && SUCCEEDED(advanced->GetDesc1(&color))) {
                info.hdr=color.ColorSpace==DXGI_COLOR_SPACE_RGB_FULL_G2084_NONE_P2020;
                if(info.hdr) {
                    info.white=sdrWhite(info.monitor);
                    float maxNits=color.MaxLuminance>0?color.MaxLuminance:600.f;
                    info.peak=std::clamp(maxNits/80.f,info.white,25.f);
                }
            }
            return info;
        }
    }
    return info;
}

struct Capture {
    GraphicsCaptureItem item{nullptr};
    Direct3D11CaptureFramePool pool{nullptr};
    GraphicsCaptureSession session{nullptr};
    std::shared_ptr<winrt::handle> signal;
    int width{}, height{};
    int64_t stamp{}, lastPacket{};
    double period{};
    bool floating=false;
    int colorMode=0;

    Capture(Gpu& gpu, HWND source, int mode=0, bool hdrDesktop=false) : floating(mode!=0 && hdrDesktop), colorMode(mode) {
        if (!GraphicsCaptureSession::IsSupported()) throw hresult_error(E_NOTIMPL,L"Captura indisponivel no Windows.");
        auto factory=get_activation_factory<GraphicsCaptureItem,IGraphicsCaptureItemInterop>();
        check_hresult(factory->CreateForWindow(source,winrt::guid_of<GraphicsCaptureItem>(),winrt::put_abi(item)));
        auto size=item.Size();
        width=size.Width; height=size.Height;
        if (width<128 || height<128 || width>8192 || height>8192)
            throw hresult_error(E_INVALIDARG,L"Restaure a janela do RuneLite e tente novamente.");
        auto dxgi=gpu.device.as<IDXGIDevice>();
        winrt::com_ptr<IInspectable> inspectable;
        check_hresult(CreateDirect3D11DeviceFromDXGIDevice(dxgi.get(),inspectable.put()));
        auto device=inspectable.as<Direct3D11::IDirect3DDevice>();
        pool=Direct3D11CaptureFramePool::CreateFreeThreaded(device, floating?DirectXPixelFormat::R16G16B16A16Float:DirectXPixelFormat::B8G8R8A8UIntNormalized,3,size);
        signal=std::make_shared<winrt::handle>(CreateEventW(nullptr,FALSE,FALSE,nullptr));
        check_bool(bool(*signal));
        pool.FrameArrived([event=signal](auto&&,auto&&) { SetEvent(event->get()); });
        session=pool.CreateCaptureSession(item);
        session.IsCursorCaptureEnabled(false);
        session.IsBorderRequired(false);
        if(session.IsBorderRequired()) throw hresult_error(E_ACCESSDENIED,L"Window capture requires a border.");
        gpu.resize(width,height,floating);
        session.StartCapture();
    }
    ~Capture() {
        try { session.Close(); pool.Close(); } catch (...) {}
    }

    // Keep only the latest queued surface. Copy on GPU before releasing the frame.
    bool read(Gpu& gpu) {
        // A coalesced notification may already be set when the swap chain
        // becomes ready. Only future arrivals should preempt this pair.
        ResetEvent(signal->get());
        Direct3D11CaptureFrame frame{nullptr};
        for(int i=0;i<3;++i) {
            auto candidate=pool.TryGetNextFrame();
            if(!candidate) break;
            int64_t time=candidate.SystemRelativeTime().count();
            if(lastPacket && time<=lastPacket) continue;
            double dt=(time-lastPacket)/1.e7;
            if(lastPacket && dt>0.001 && dt<0.125)
                period=period==0?dt:0.85*period+0.15*dt;
            else period=0;
            lastPacket=time;
            frame=std::move(candidate);
        }
        if(!frame) return false;
        auto size=frame.ContentSize();
        if(size.Width!=width || size.Height!=height)
            throw hresult_error(E_ABORT,L"Tamanho alterado. Use Ctrl+Alt+F8 para retomar.");
        auto access=frame.Surface().as<::Windows::Graphics::DirectX::Direct3D11::IDirect3DDxgiInterfaceAccess>();
        com_ptr<ID3D11Texture2D> input;
        check_hresult(access->GetInterface(__uuidof(ID3D11Texture2D),input.put_void()));
        D3D11_TEXTURE2D_DESC d{};
        input->GetDesc(&d);
        if(d.Width<gpu.w || d.Height<gpu.h || d.Format!=(floating?DXGI_FORMAT_R16G16B16A16_FLOAT:Gpu::bgra))
            throw hresult_error(E_FAIL,L"Formato de captura inesperado.");
        std::swap(gpu.newer,gpu.older);
        D3D11_BOX region{0,0,0,gpu.w,gpu.h,1};
        gpu.ctx->CopySubresourceRegion(floating?gpu.floatInput.data.get():gpu.newer.data.get(),0,0,0,0,input.get(),0,&region);
        if(floating) gpu.convertCapture(colorMode);
        gpu.newer.needsMips=true;
        stamp=lastPacket;
        return true;
    }
};

static RECT bounds(HWND window) {
    RECT r{};
    check_hresult(DwmGetWindowAttribute(window,DWMWA_EXTENDED_FRAME_BOUNDS,&r,sizeof r));
    return r;
}

static int refreshRate(HWND window) {
    MONITORINFOEXW mi{};
    mi.cbSize=sizeof mi;
    DEVMODEW mode{};
    mode.dmSize=sizeof mode;
    if(GetMonitorInfoW(MonitorFromWindow(window,MONITOR_DEFAULTTONEAREST),&mi) &&
       EnumDisplaySettingsW(mi.szDevice,ENUM_CURRENT_SETTINGS,&mode) && mode.dmDisplayFrequency>1)
        return int(mode.dmDisplayFrequency);
    return 60;
}

static bool visibleSource(HWND window) {
    if(!window || !IsWindowVisible(window) || IsIconic(window)) return false;
    DWORD cloaked=0;
    return SUCCEEDED(DwmGetWindowAttribute(window,DWMWA_CLOAKED,&cloaked,sizeof cloaked)) && !cloaked;
}

static bool runeLite(HWND window) {
    if(!visibleSource(window)) return false;
    wchar_t title[256]{}, name[64]{};
    GetWindowTextW(window,title,256);
    GetClassNameW(window,name,64);
    return wcscmp(name,L"SunAwtFrame")==0 &&
        (wcscmp(title,L"RuneLite")==0 || wcsncmp(title,L"RuneLite - ",11)==0);
}

static LRESULT CALLBACK procedure(HWND window, UINT msg, WPARAM wp, LPARAM lp) {
    if(msg==WM_NCHITTEST) return HTTRANSPARENT;
    if(msg==WM_MOUSEACTIVATE) return MA_NOACTIVATE;
    if(msg==WM_CLOSE) { PostQuitMessage(0); return 0; }
    return DefWindowProcW(window,msg,wp,lp);
}

struct Window {
    HWND handle{};
    Window(bool overlay, int x,int y,int width,int height) {
        DWORD style=WS_EX_NOACTIVATE|WS_EX_TOOLWINDOW;
        if(overlay) style|=WS_EX_LAYERED|WS_EX_TRANSPARENT|WS_EX_NOREDIRECTIONBITMAP;
        handle=check_pointer(CreateWindowExW(style,L"HDExternalView",L"117hd Extended Externo",
            WS_POPUP,x,y,width,height,nullptr,nullptr,GetModuleHandleW(nullptr),nullptr));
    }
    Window(const Window&)=delete;
    ~Window() { if(handle) DestroyWindow(handle); }
};

// Keep our click-through surface immediately above the source, below apps covering it.
// Never change the source window, its owner or the user's foreground selection.
static bool placeSurface(HWND overlay, HWND source, int width, int height) {
    if(!visibleSource(source)) {
        ShowWindow(overlay,SW_HIDE);
        return false;
    }
    RECT r=bounds(source), current{};
    if(std::abs(r.right-r.left-width)>2 || std::abs(r.bottom-r.top-height)>2)
        throw hresult_error(E_ABORT,L"Window resized.");
    check_bool(GetWindowRect(overlay,&current));
    HWND above=GetWindow(source,GW_HWNDPREV);
    bool aligned=above==overlay;
    bool moved=current.left!=r.left || current.top!=r.top;
    if(aligned && !moved && IsWindowVisible(overlay)) return true;
    UINT flags=SWP_SHOWWINDOW|SWP_NOACTIVATE|SWP_NOOWNERZORDER|SWP_NOSIZE;
    if(aligned) flags|=SWP_NOZORDER;
    if(!moved) flags|=SWP_NOMOVE;
    // Inserting after a topmost window would promote our normal surface too.
    if(above && (GetWindowLongPtrW(above,GWL_EXSTYLE)&WS_EX_TOPMOST) &&
            !(GetWindowLongPtrW(source,GWL_EXSTYLE)&WS_EX_TOPMOST)) above=HWND_TOP;
    check_bool(SetWindowPos(overlay,aligned?HWND_TOP:above,r.left,r.top,0,0,flags));
    return true;
}

struct Schedule {
    double credit{};
    static int expired(int drawn, int slots, bool adaptive, HANDLE signal) {
        int pending=slots-drawn-1;
        return adaptive && pending>0 && WaitForSingleObject(signal,0)==WAIT_OBJECT_0 ? pending : 0;
    }
    int count(int limit, double inputPeriod, int hz, bool valid, bool adaptive=true) {
        if(!valid || !adaptive || inputPeriod<=0) { credit=0; return valid && !adaptive ? limit : 1; }
        double slots=std::clamp(inputPeriod*hz,1.,double(limit))+credit;
        int n=std::clamp(int(std::round(slots)),1,limit);
        credit=slots-n;
        return n;
    }
};

struct Control {
    int factor=1;
    int strength=0;
    int colorMode=0;
    bool enabled=false, adaptive=true, neural=false, loggedIn=false, split=false;

    // One complete 4-byte state per update. Reject unknown versions and out-of-range values.
    bool apply(const BYTE (&data)[4]) {
        if(data[0]!=1 || (data[1]&~247) || (data[1]>>6)==3 || data[2]<1 || data[2]>8 || data[3]>100) return false;
        enabled=data[1]&1;
        adaptive=data[1]&2;
        neural=data[1]&4;
        loggedIn=data[1]&16;
        split=data[1]&32;
        colorMode=data[1]>>6;
        factor=data[2];
        strength=data[3];
        return true;
    }

    bool capturing() const { return enabled && loggedIn && (factor>1 || amount()>0 || colorMode!=0); }
    int outputFps(int presented, int generated, ULONGLONG elapsed) const {
        if(!capturing() || factor==1 || generated==0 || !elapsed) return 0;
        return int((presented*1000ULL + elapsed/2)/elapsed);
    }
    float amount() const { return neural ? strength/100.f : 0.f; }
};

// Windows Graphics Capture timestamps and QPC share a time base.
// Measure submissions, not scanout time or end-to-end input latency.
static int64_t now100ns() {
    static const int64_t frequency=[] { LARGE_INTEGER f; QueryPerformanceFrequency(&f); return f.QuadPart; }();
    LARGE_INTEGER t;
    QueryPerformanceCounter(&t);
    return t.QuadPart/frequency*10000000 + t.QuadPart%frequency*10000000/frequency;
}

struct Timing {
    int64_t previous{}, ageSum{};
    int samples{}, ageCount{}, skipped{};
    int64_t intervals[1024]{};

    void record(int64_t captured, int64_t submitted) {
        if(previous && submitted>previous && samples<1024)
            intervals[samples++]=submitted-previous;
        previous=submitted;
        if(submitted>=captured) {
            ageSum+=submitted-captured;
            ++ageCount;
        }
    }

    int p95us() {
        if(!samples) return 0;
        int index=(samples*95-1)/100;
        std::nth_element(intervals,intervals+index,intervals+samples);
        return int(intervals[index]/10);
    }
    int meanAgeUs() const { return ageCount ? int(ageSum/ageCount/10) : 0; }

    void report(int generated) {
        printf("TIMING %d %d %d %d\n",meanAgeUs(),p95us(),generated,skipped);
        ageSum=ageCount=samples=skipped=0;
    }
};

struct Session {
    HWND source;
    ColorInfo color;
    int colorMode;
    Gpu gpu;
    Capture capture;
    Window window;
    Display display;
    Schedule schedule;
    Timing timing;
    bool history=false;
    int hz, slots=1, drawn=1, presented=0, generated=0;
    bool allowed=false, visible=false;
    ULONGLONG last=0, statsStart=GetTickCount64(), lastProgress=statsStart, lastColorCheck=statsStart;

    void protect(const MaskPacket& mask) {
        RECT frame{};
        if(mask.valid() && GetWindowRect(source,&frame))
            gpu.protect(mask,frame,bounds(source));
    }

    void resetRate() {
        timing={};
        history=false;
        schedule.credit=0;
        drawn=slots=1;
        puts("FPS 0");
        statsStart=GetTickCount64();
        presented=generated=0;
    }
    ~Session() { ShowWindow(window.handle,SW_HIDE); puts("FPS 0"); }

    explicit Session(HWND hwnd,int mode=0) : source(hwnd),color(mode?monitorColor(hwnd):ColorInfo{}),
        colorMode(mode),capture(gpu,source,mode,color.hdr),
        window(true,0,0,capture.width,capture.height),display(gpu,window.handle,mode==1 && color.hdr),hz(refreshRate(hwnd)) {
        gpu.hdrOutput=display.hdr;
        gpu.whiteScale=color.white;
        gpu.peakScale=color.peak;
        if(mode==1) puts(display.hdr?"COLOR HDR":"COLOR SDR_FALLBACK");
        else if(mode==2) puts("COLOR SDR");
        else puts("COLOR DEFAULT");
        printf("Captura sem borda do DEV: %u x %u, monitor %d Hz.\n",gpu.w,gpu.h,hz);
    }

    bool colorChanged() {
        if(!colorMode) return false;
        auto now=GetTickCount64();
        if(now-lastColorCheck<1000) return false;
        lastColorCheck=now;
        auto current=monitorColor(source);
        return current.monitor!=color.monitor || current.hdr!=color.hdr ||
            std::abs(current.white-color.white)>.02f || std::abs(current.peak-color.peak)>.05f;
    }

    void tick(const Control& state) {
        ULONGLONG now=GetTickCount64();
        // Background renderers can stop delivering frames while obscured. Keep the
        // session open and resume with fresh history instead of failing on Alt+Tab.
        if(visible) visible=placeSurface(window.handle,source,capture.width,capture.height);
        if(GetForegroundWindow()!=source) lastProgress=now;
        if(now-lastProgress>(last?8000u:3500u))
            throw hresult_error(E_ABORT,L"O Windows nao entregou imagens da janela.");
        if(last && now-last>350 && presented) resetRate();
        HANDLE event = !allowed ? display.ready.get() : capture.signal->get();
        DWORD result=MsgWaitForMultipleObjectsEx(1,&event,16,QS_ALLINPUT,MWMO_INPUTAVAILABLE);
        if(result==WAIT_FAILED) winrt::throw_last_error();
        if(result==WAIT_OBJECT_0+1) return;
        if(!allowed && result!=WAIT_OBJECT_0) return;
        allowed=true;

        // When a newer capture arrives early, finish the current pair with
        // its real frame instead of displaying more outdated intermediates.
        int expired=Schedule::expired(drawn,slots,state.adaptive,capture.signal->get());
        timing.skipped+=expired;
        drawn+=expired;
        if(drawn==slots) {
            auto before=capture.stamp;
            auto priorPeriod=capture.period;
            if(!capture.read(gpu)) return;
            lastProgress=last=GetTickCount64();
            double gap=(capture.stamp-before)/1.e7;
            bool continuous=history && before && gap<0.125 && visible &&
                (priorPeriod<=0 || gap<=std::max(0.035,priorPeriod*2.5));
            history=true;
            slots=schedule.count(state.factor,capture.period,hz,continuous,state.adaptive);
            drawn=0;
            if(slots>1) gpu.estimateMotion();
        }
        if(!visibleSource(source)) return;
        if(now-statsStart>=1000) {
            hz=refreshRate(source);
            timing.report(generated);
            printf("FPS %d\n",state.outputFps(presented,generated,now-statsStart));
            statsStart=now;
            presented=generated=0;
        }
        ++drawn;
        gpu.draw(display.view.get(),float(drawn)/slots,state.amount(),state.split);
        HRESULT hr=display.chain->Present(1,0);
        check_hresult(hr);
        allowed=false;
        if(hr!=S_OK) { resetRate(); return; }
        timing.record(capture.stamp,now100ns());
        ++presented;
        if(drawn<slots) ++generated;
        if(!visible) visible=placeSurface(window.handle,source,capture.width,capture.height);
    }
};

#include "checks.h"

// Private inherited pipes only. The parent passes its own PID, never an account or a window title.
static bool ownedTarget(HWND target, DWORD pid) {
    DWORD owner=0;
    return target && GetWindowThreadProcessId(target,&owner) && owner==pid && runeLite(target);
}

// Resolve only our parent JVM's RuneLite frame. Never follow focus to another app.
static HWND findTarget(DWORD pid) {
    struct Search { DWORD pid; HWND found; } search{pid,nullptr};
    EnumWindows([](HWND hwnd, LPARAM data) -> BOOL {
        auto& result=*reinterpret_cast<Search*>(data);
        if(!ownedTarget(hwnd,result.pid)) return TRUE;
        result.found=hwnd;
        return FALSE;
    },reinterpret_cast<LPARAM>(&search));
    return search.found;
}

static int managed(DWORD pid, bool probe) {
    HANDLE pipe=GetStdHandle(STD_INPUT_HANDLE);
    if(GetFileType(pipe)!=FILE_TYPE_PIPE || (!probe && pid==0)) return 2;
    if(!probe) {
        for(int i=0;i<5;++i) {
            if(i==3) continue; // F11 is no longer reserved.
            if(!RegisterHotKey(nullptr,i+1,MOD_CONTROL|MOD_ALT|MOD_NOREPEAT,VK_F8+i)) {
                printf("KEY_BUSY %d\n",8+i);
                if(i==4) return 3;
            }
        }
    }
    Control state;
    MaskPacket mask{};
    bool maskChanged=false;
    std::unique_ptr<Session> active;
    printf("READY 1\n");
    ULONGLONG retryAt=0;
    int failures=0;
    bool consent=false;
    HWND target=nullptr;
    for(;;) {
        DWORD bytes=0;
        if(!PeekNamedPipe(pipe,nullptr,0,nullptr,&bytes,nullptr)) return 0;
        while(bytes>=4) {
            BYTE data[4];
            DWORD n=0;
            if(!PeekNamedPipe(pipe,data,4,&n,nullptr,nullptr) || n!=4) return 4;
            if(data[0]==2) {
                if(bytes<sizeof mask) break;
                if(!ReadFile(pipe,&mask,sizeof mask,&n,nullptr) || n!=sizeof mask || !mask.valid()) return 4;
                bytes-=n;
                maskChanged=true;
                if(probe) puts("MASK OK");
                continue;
            }
            Control previous=state;
            if(!ReadFile(pipe,data,4,&n,nullptr) || n!=4 || !state.apply(data)) return 4;
            bytes-=4;
            if(!state.capturing() || previous.colorMode!=state.colorMode) active.reset();
            else if(active && (previous.factor!=state.factor || previous.adaptive!=state.adaptive))
                active->resetRate();
            if(probe) printf("STATE %u %u %u\n",unsigned(data[1]),unsigned(state.factor),unsigned(state.strength));
        }
        MSG msg{};
        while(PeekMessageW(&msg,nullptr,0,0,PM_REMOVE)) {
            if(msg.message==WM_QUIT) return 0;
            if(msg.message==WM_HOTKEY) {
                if(msg.wParam==5) { puts("EXIT"); return 0; }
                if(!ownedTarget(GetForegroundWindow(),pid)) continue;
                if(msg.wParam==1 && state.enabled) {
                    state.enabled=false;
                    active.reset();
                }
                printf("KEY %u\n",unsigned(msg.wParam+7));
            } else { TranslateMessage(&msg); DispatchMessageW(&msg); }
        }
        if(probe || !state.capturing()) target=nullptr;
        else if(!ownedTarget(target,pid)) target=findTarget(pid);
        if(!target) {
            active.reset();
            failures=0;
            MsgWaitForMultipleObjectsEx(0,nullptr,60,QS_ALLINPUT,MWMO_INPUTAVAILABLE);
            continue;
        }
        try {
            if(active && (active->source!=target || active->colorChanged())) active.reset();
            if(!active) {
                if(GetTickCount64()<retryAt) { Sleep(30); continue; }
                if(!consent) {
                    if(!allowBorderless(false)) return 6;
                    consent=true;
                    continue; // Recheck the parent and window after the system prompt.
                }
                active=std::make_unique<Session>(target,state.colorMode);
                maskChanged=true;
            }
            if(maskChanged) {
                active->protect(mask);
                maskChanged=false;
            }
            active->tick(state);
            if(active->visible) failures=0;
        } catch(const hresult_error& e) {
            active.reset();
            printf("CAPTURE_ERROR %08x\n",unsigned(e.code().value));
            if(e.code()==E_ACCESSDENIED || e.code()==E_NOINTERFACE) return 6;
            if(++failures>=3) return 5;
            retryAt=GetTickCount64()+400;
        }
    }
}

int wmain(int argc, wchar_t** argv) {
    setvbuf(stdout,nullptr,_IONBF,0);
    SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    try {
        winrt::init_apartment(winrt::apartment_type::multi_threaded);
        WNDCLASSW wc{};
        wc.hInstance=GetModuleHandleW(nullptr);
        wc.lpfnWndProc=procedure;
        wc.lpszClassName=L"HDExternalView";
        check_bool(RegisterClassW(&wc)!=0);
        if(argc==2 && !wcscmp(argv[1],L"--test")) return test();
        if(argc==2 && !wcscmp(argv[1],L"--probe")) return managed(0,true);
        if(argc==3 && !wcscmp(argv[1],L"--dev")) return managed(wcstoul(argv[2],nullptr,10),false);
        return 2;
    } catch(const hresult_error& e) {
        printf("Erro 0x%08x: %ls\n",unsigned(e.code().value),e.message().c_str());
        return 1;
    }
}
