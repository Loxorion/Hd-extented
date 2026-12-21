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
    int packets{};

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
            ++packets;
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
    int count(int limit, double inputPeriod, int hz, bool valid) {
        if(!valid || inputPeriod<=0) { credit=0; return 1; }
        double slots=std::clamp(inputPeriod*hz,1.,double(limit))+credit;
        int n=std::clamp(int(std::round(slots)),1,limit);
        credit=slots-n;
        return n;
    }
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

    ~Session() { ShowWindow(window.handle,SW_HIDE); }

    explicit Session(HWND hwnd) : source(hwnd), capture(gpu,source),
        window(true,0,0,capture.width,capture.height),display(gpu,window.handle),hz(refreshRate(hwnd)) {
        gpu.status(L"HD Externo   |   Iniciando...   |   Ctrl+Alt+F12 sai");
        printf("Captura da janela ativa: %u x %u, monitor %d Hz.\n",gpu.w,gpu.h,hz);
    }

    void tick(int factor, bool neural, bool hud) {
        ULONGLONG now=GetTickCount64();
        if((!last && now-started>3500) || (last && now-last>8000))
            throw hresult_error(E_ABORT,L"O Windows nao entregou imagens da janela.");
        if(last && now-last>350 && visible) {
            ShowWindow(window.handle,SW_HIDE);
            visible=false;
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
            slots=schedule.count(factor,capture.period,hz,continuous);
            drawn=0;
            if(slots>1) gpu.estimateMotion();
        }
        if(GetForegroundWindow()!=source || !runeLite(source)) return;
        RECT r=bounds(source);
        if(std::abs(r.right-r.left-capture.width)>2 || std::abs(r.bottom-r.top-capture.height)>2)
            throw hresult_error(E_ABORT,L"Janela redimensionada. Retome com Ctrl+Alt+F8.");
        if(now-statsStart>=1000) {
            hz=refreshRate(source);
            double s=(now-statsStart)*.001;
            wchar_t text[128];
            swprintf_s(text,L"%dx max  |  Entrada %.0f  Saida %.0f  Gerados %.0f  |  %ls",factor,
                capture.packets/s,presented/s,generated/s,neural?L"Neural local":L"Normal");
            gpu.status(text);
            printf("%ls    (apresentacoes enviadas/s)\n",text);
            statsStart=now;
            presented=generated=capture.packets=0;
        }
        ++drawn;
        gpu.draw(display.view.get(),float(drawn)/slots,neural,hud);
        check_hresult(display.chain->Present(1,0));
        allowed=false;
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

static void run() {
    const int keys[]={VK_F8,VK_F9,VK_F10,VK_F11,VK_F12};
    for(int i=0;i<5;++i) {
        if(!RegisterHotKey(nullptr,i+1,MOD_CONTROL|MOD_ALT|MOD_NOREPEAT,keys[i]))
            throw hresult_error(E_FAIL,L"Atalho em uso. Confira se outra copia ja esta aberta.");
    }
    SetConsoleTitleW(L"HD Extended Externo | Ctrl+Alt+F12 para sair");
    puts("HD EXTENDED  |  EXTERNO\n"
         "Abra o RuneLite normal. Com o jogo em primeiro plano, pressione Ctrl+Alt+F8.\n"
         "Ctrl+Alt+F8   Iniciar / parar captura da janela\n"
         "Ctrl+Alt+F9   Alternar limite de geracao 4x, 2x ou 1x\n"
         "Ctrl+Alt+F10  Filtro neural local (sem DLSS)\n"
         "Ctrl+Alt+F11  Mostrar / ocultar contadores\n"
         "Ctrl+Alt+F12  Sair e remover a sobreposicao\n"
         "Alt+Tab encerra a captura. Use F8 com Ctrl+Alt para retomar.\n"
         "Inicial: 4x maximo, filtro desligado. Nao grava imagens.");
    std::unique_ptr<Session> active;
    int factor=4;
    bool neural=false, hud=true;
    for(;;) {
        try {
            MSG msg{};
            while(PeekMessageW(&msg,nullptr,0,0,PM_REMOVE)) {
                if(msg.message==WM_QUIT) return;
                if(msg.message==WM_HOTKEY) {
                    switch(msg.wParam) {
                    case 1:
                        if(active) { active.reset(); puts("Captura encerrada."); }
                        else {
                            HWND target=GetForegroundWindow();
                            if(runeLite(target)) active=std::make_unique<Session>(target);
                            else puts("Coloque a janela do RuneLite em primeiro plano e tente novamente.");
                        }
                        break;
                    case 2: factor=factor==4?2:factor==2?1:4; printf("Limite: %dx\n",factor); break;
                    case 3: neural=!neural; printf("Neural local: %s\n",neural?"ligado":"desligado"); break;
                    case 4: hud=!hud; break;
                    case 5: return;
                    }
                } else { TranslateMessage(&msg); DispatchMessageW(&msg); }
            }
            if(!active) { WaitMessage(); continue; }
            if(active->source!=GetForegroundWindow() || !runeLite(active->source)) {
                active.reset();
                puts("Janela sem foco. Captura encerrada.");
                continue;
            }
            active->tick(factor,neural,hud);
        } catch(const hresult_error& err) {
            active.reset();
            printf("Captura encerrada (0x%08x). %ls\n",unsigned(err.code().value),err.message().c_str());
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
        run();
        return 0;
    } catch(const hresult_error& e) {
        printf("Erro 0x%08x: %ls\n",unsigned(e.code().value),e.message().c_str());
        if(argc==1) Sleep(5000);
        return 1;
    }
}
