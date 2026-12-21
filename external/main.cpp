#include <windows.h>
#include <dwmapi.h>
#include <winrt/base.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Graphics.Capture.h>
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

struct Capture {
    GraphicsCaptureItem item{nullptr};
    Direct3D11CaptureFramePool pool{nullptr};
    GraphicsCaptureSession session{nullptr};
    std::shared_ptr<winrt::handle> signal;
    int width{}, height{};
    int64_t stamp{}, lastPacket{};
    double period{};

    Capture(Gpu& gpu, HWND source) {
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
        pool=Direct3D11CaptureFramePool::CreateFreeThreaded(device, DirectXPixelFormat::B8G8R8A8UIntNormalized,3,size);
        signal=std::make_shared<winrt::handle>(CreateEventW(nullptr,FALSE,FALSE,nullptr));
        check_bool(bool(*signal));
        pool.FrameArrived([event=signal](auto&&,auto&&) { SetEvent(event->get()); });
        session=pool.CreateCaptureSession(item);
        session.IsCursorCaptureEnabled(false);
        gpu.resize(width,height);
        session.StartCapture();
    }
    ~Capture() {
        try { session.Close(); pool.Close(); } catch (...) {}
    }

    // Keep only the latest queued surface. Copy on GPU before releasing the frame.
    bool read(Gpu& gpu) {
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
        if(d.Width<gpu.w || d.Height<gpu.h || d.Format!=Gpu::bgra)
            throw hresult_error(E_FAIL,L"Formato de captura inesperado.");
        std::swap(gpu.newer,gpu.older);
        D3D11_BOX region{0,0,0,gpu.w,gpu.h,1};
        gpu.ctx->CopySubresourceRegion(gpu.newer.data.get(),0,0,0,0,input.get(),0,&region);
        gpu.ctx->GenerateMips(gpu.newer.srv.get());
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

static bool runeLite(HWND window) {
    if(!window || !IsWindowVisible(window) || IsIconic(window)) return false;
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
        if(overlay) style|=WS_EX_TOPMOST|WS_EX_LAYERED|WS_EX_TRANSPARENT|WS_EX_NOREDIRECTIONBITMAP;
        handle=check_pointer(CreateWindowExW(style,L"HDExternalView",L"HD Extended Externo",
            WS_POPUP,x,y,width,height,nullptr,nullptr,GetModuleHandleW(nullptr),nullptr));
    }
    Window(const Window&)=delete;
    ~Window() { if(handle) DestroyWindow(handle); }
};

struct Schedule {
    double credit{};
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
    bool enabled=false, adaptive=true, neural=false, hud=true, loggedIn=false, split=false;

    // One complete 4-byte state per update. Reject unknown versions and out-of-range values.
    bool apply(const BYTE (&data)[4]) {
        if(data[0]!=1 || data[1]>63 || data[2]<1 || data[2]>4 || data[3]>100) return false;
        enabled=data[1]&1;
        adaptive=data[1]&2;
        neural=data[1]&4;
        hud=data[1]&8;
        loggedIn=data[1]&16;
        split=data[1]&32;
        factor=data[2];
        strength=data[3];
        return true;
    }

    bool capturing() const { return enabled && loggedIn && (factor>1 || amount()>0); }
    int outputFps(int presented, int generated, ULONGLONG elapsed) const {
        if(!capturing() || !hud || factor==1 || generated==0 || !elapsed) return 0;
        return int((presented*1000ULL + elapsed/2)/elapsed);
    }
    float amount() const { return neural ? strength/100.f : 0.f; }
};

struct Session {
    HWND source;
    Gpu gpu;
    Capture capture;
    Window window;
    Display display;
    Schedule schedule;
    int hz, slots=1, drawn=1, presented=0, generated=0;
    bool allowed=false, visible=false;
    ULONGLONG last=0, statsStart=GetTickCount64(), started=statsStart;

    void resetRate() {
        puts("FPS 0");
        statsStart=GetTickCount64();
        presented=generated=0;
    }
    ~Session() { ShowWindow(window.handle,SW_HIDE); puts("FPS 0"); }

    explicit Session(HWND hwnd) : source(hwnd), capture(gpu,source),
        window(true,0,0,capture.width,capture.height),display(gpu,window.handle),hz(refreshRate(hwnd)) {
        printf("Captura da janela ativa: %u x %u, monitor %d Hz.\n",gpu.w,gpu.h,hz);
    }

    void tick(const Control& state) {
        ULONGLONG now=GetTickCount64();
        if((!last && now-started>3500) || (last && now-last>8000))
            throw hresult_error(E_ABORT,L"O Windows nao entregou imagens da janela.");
        if(last && now-last>350 && visible) {
            ShowWindow(window.handle,SW_HIDE);
            visible=false;
            resetRate();
        }
        HANDLE event = !allowed ? display.ready.get() : capture.signal->get();
        DWORD result=MsgWaitForMultipleObjectsEx(1,&event,16,QS_ALLINPUT,MWMO_INPUTAVAILABLE);
        if(result==WAIT_FAILED) winrt::throw_last_error();
        if(result==WAIT_OBJECT_0+1) return;
        if(!allowed && result!=WAIT_OBJECT_0) return;
        allowed=true;

        if(drawn==slots) {
            auto before=capture.stamp;
            if(!capture.read(gpu)) return;
            last=GetTickCount64();
            bool continuous=before && capture.stamp-before<1'250'000 && visible;
            slots=schedule.count(state.factor,capture.period,hz,continuous,state.adaptive);
            drawn=0;
            if(slots>1) gpu.estimateMotion();
        }
        if(GetForegroundWindow()!=source || !runeLite(source)) return;
        RECT r=bounds(source);
        if(std::abs(r.right-r.left-capture.width)>2 || std::abs(r.bottom-r.top-capture.height)>2)
            throw hresult_error(E_ABORT,L"Janela redimensionada. Retome com Ctrl+Alt+F8.");
        if(now-statsStart>=1000) {
            hz=refreshRate(source);
            printf("FPS %d\n",state.outputFps(presented,generated,now-statsStart));
            statsStart=now;
            presented=generated=0;
        }
        ++drawn;
        gpu.draw(display.view.get(),float(drawn)/slots,state.amount(),false,state.split);
        HRESULT hr=display.chain->Present(1,0);
        check_hresult(hr);
        allowed=false;
        if(hr!=S_OK) { resetRate(); return; }
        ++presented;
        if(drawn<slots) ++generated;
        if(GetForegroundWindow()!=source) return;
        RECT current{};
        GetWindowRect(window.handle,&current);
        if(!visible || r.left!=current.left || r.top!=current.top) {
            check_bool(SetWindowPos(window.handle,HWND_TOPMOST,r.left,r.top,capture.width,capture.height,
                SWP_SHOWWINDOW|SWP_NOACTIVATE));
            visible=true;
        }
    }
};

#include "checks.h"

// Private inherited pipes only. The parent passes its own PID, never an account or a window title.
static bool ownedTarget(HWND target, DWORD pid) {
    DWORD owner=0;
    return target && GetWindowThreadProcessId(target,&owner) && owner==pid && runeLite(target);
}

static int managed(DWORD pid, bool probe) {
    HANDLE pipe=GetStdHandle(STD_INPUT_HANDLE);
    if(GetFileType(pipe)!=FILE_TYPE_PIPE || (!probe && pid==0)) return 2;
    if(!probe) {
        for(int i=0;i<5;++i) {
            if(!RegisterHotKey(nullptr,i+1,MOD_CONTROL|MOD_ALT|MOD_NOREPEAT,VK_F8+i)) {
                printf("KEY_BUSY %d\n",8+i);
                if(i==4) return 3;
            }
        }
    }
    Control state;
    std::unique_ptr<Session> active;
    printf("READY 1\n");
    ULONGLONG retryAt=0;
    int failures=0;
    for(;;) {
        DWORD bytes=0;
        if(!PeekNamedPipe(pipe,nullptr,0,nullptr,&bytes,nullptr)) return 0;
        while(bytes>=4) {
            BYTE data[4];
            DWORD n=0;
            Control previous=state;
            if(!ReadFile(pipe,data,4,&n,nullptr) || n!=4 || !state.apply(data)) return 4;
            bytes-=4;
            if(!state.capturing()) active.reset();
            else if(active && (previous.factor!=state.factor || previous.hud!=state.hud || previous.adaptive!=state.adaptive))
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
        HWND target=GetForegroundWindow();
        if(probe || !state.capturing() || !ownedTarget(target,pid)) {
            active.reset();
            failures=0;
            MsgWaitForMultipleObjectsEx(0,nullptr,60,QS_ALLINPUT,MWMO_INPUTAVAILABLE);
            continue;
        }
        try {
            if(active && active->source!=target) active.reset();
            if(!active) {
                if(GetTickCount64()<retryAt) { Sleep(30); continue; }
                active=std::make_unique<Session>(target);
            }
            active->tick(state);
            if(active->visible) failures=0;
        } catch(const hresult_error& e) {
            active.reset();
            printf("CAPTURE_ERROR %08x\n",unsigned(e.code().value));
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
