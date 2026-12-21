#pragma once
#include <d3d11.h>
#include <dxgi1_3.h>
#include <dcomp.h>
#include "bin/vertex.h"
#include "bin/flow.h"
#include "bin/output.h"

using winrt::com_ptr;
using winrt::check_hresult;
using winrt::check_bool;

struct Texture {
    com_ptr<ID3D11Texture2D> data;
    com_ptr<ID3D11RenderTargetView> rtv;
    com_ptr<ID3D11ShaderResourceView> srv;
};

struct Gpu {
    static constexpr auto bgra = DXGI_FORMAT_B8G8R8A8_UNORM;
    static constexpr UINT hudW=410, hudH=24;
    com_ptr<ID3D11Device> device;
    com_ptr<ID3D11DeviceContext> ctx;
    com_ptr<ID3D11VertexShader> triangle;
    com_ptr<ID3D11PixelShader> flow, output;
    com_ptr<ID3D11SamplerState> sampler;
    com_ptr<ID3D11Buffer> constants;
    Texture older, newer, motion, hud;
    UINT w=0, h=0;
    struct Settings { float dx, dy, phase, neural, hudWidth, hudHeight, pad[2]; };

    Gpu() {
        D3D_FEATURE_LEVEL wanted = D3D_FEATURE_LEVEL_11_0;
        check_hresult(D3D11CreateDevice(nullptr,D3D_DRIVER_TYPE_HARDWARE,nullptr,
            D3D11_CREATE_DEVICE_BGRA_SUPPORT,&wanted,1,D3D11_SDK_VERSION,device.put(),nullptr,ctx.put()));
        check_hresult(device->CreateVertexShader(vertexCode,sizeof vertexCode,nullptr,triangle.put()));
        check_hresult(device->CreatePixelShader(flowCode,sizeof flowCode,nullptr,flow.put()));
        check_hresult(device->CreatePixelShader(outputCode,sizeof outputCode,nullptr,output.put()));
        D3D11_SAMPLER_DESC s{};
        s.Filter=D3D11_FILTER_MIN_MAG_MIP_LINEAR;
        s.AddressU=s.AddressV=s.AddressW=D3D11_TEXTURE_ADDRESS_CLAMP;
        s.MaxLOD=FLT_MAX;
        s.ComparisonFunc=D3D11_COMPARISON_NEVER;
        check_hresult(device->CreateSamplerState(&s,sampler.put()));
        D3D11_BUFFER_DESC b{};
        b.ByteWidth=sizeof(Settings);
        b.BindFlags=D3D11_BIND_CONSTANT_BUFFER;
        check_hresult(device->CreateBuffer(&b,nullptr,constants.put()));
        ctx->IASetPrimitiveTopology(D3D11_PRIMITIVE_TOPOLOGY_TRIANGLELIST);
        ctx->VSSetShader(triangle.get(),nullptr,0);
        auto ss=sampler.get();
        ctx->PSSetSamplers(0,1,&ss);
        auto cb=constants.get();
        ctx->PSSetConstantBuffers(0,1,&cb);
        hud=texture(hudW,hudH);
    }

    Texture texture(UINT width, UINT height, DXGI_FORMAT fmt=bgra, UINT levels=1) {
        Texture t;
        D3D11_TEXTURE2D_DESC d{};
        d.Width=width; d.Height=height; d.Format=fmt;
        d.ArraySize=d.SampleDesc.Count=1;
        d.MipLevels=levels;
        d.BindFlags=D3D11_BIND_SHADER_RESOURCE|D3D11_BIND_RENDER_TARGET;
        if(levels>1) d.MiscFlags=D3D11_RESOURCE_MISC_GENERATE_MIPS;
        check_hresult(device->CreateTexture2D(&d,nullptr,t.data.put()));
        check_hresult(device->CreateRenderTargetView(t.data.get(),nullptr,t.rtv.put()));
        check_hresult(device->CreateShaderResourceView(t.data.get(),nullptr,t.srv.put()));
        return t;
    }

    void resize(UINT width, UINT height) {
        w=width; h=height;
        older=texture(w,h,bgra,6);
        newer=texture(w,h,bgra,6);
        motion=texture((w+7)/8,(h+7)/8,DXGI_FORMAT_R16G16B16A16_FLOAT);
    }

    void draw(ID3D11RenderTargetView* dst, float phase, float neural, bool status, bool estimate=false, bool split=false) {
        Settings config{1.f/w,1.f/h,phase,neural,status?float(hudW):0.f,status?float(hudH):0.f,{split?1.f:0.f,0.f}};
        ctx->UpdateSubresource(constants.get(),0,nullptr,&config,0,0);
        D3D11_VIEWPORT vp{0,0,float(estimate?(w+7)/8:w),float(estimate?(h+7)/8:h),0,1};
        ctx->RSSetViewports(1,&vp);
        ctx->OMSetRenderTargets(1,&dst,nullptr);
        ctx->PSSetShader(estimate?flow.get():output.get(),nullptr,0);
        ID3D11ShaderResourceView* inputs[]={older.srv.get(),newer.srv.get(),
            estimate?nullptr:motion.srv.get(),hud.srv.get()};
        ctx->PSSetShaderResources(0,4,inputs);
        ctx->Draw(3,0);
        ID3D11ShaderResourceView* clear[4]{};
        ctx->PSSetShaderResources(0,4,clear);
        ctx->OMSetRenderTargets(0,nullptr,nullptr);
    }

    void estimateMotion() { draw(motion.rtv.get(),1,false,false,true); }

    void status(const wchar_t* text) {
        BITMAPINFO info{};
        auto& bi=info.bmiHeader;
        bi.biSize=sizeof(bi); bi.biWidth=hudW; bi.biHeight=-LONG(hudH);
        bi.biPlanes=1; bi.biBitCount=32; bi.biCompression=BI_RGB;
        void* bits=nullptr;
        HDC dc=CreateCompatibleDC(nullptr);
        HBITMAP bmp=CreateDIBSection(dc,&info,DIB_RGB_COLORS,&bits,nullptr,0);
        if(dc && bmp && bits) {
            auto old=SelectObject(dc,bmp);
            auto font=CreateFontW(-15,0,0,0,FW_SEMIBOLD,FALSE,FALSE,FALSE,DEFAULT_CHARSET,
                OUT_DEFAULT_PRECIS,CLIP_DEFAULT_PRECIS,ANTIALIASED_QUALITY,DEFAULT_PITCH,L"Segoe UI");
            auto prior=SelectObject(dc,font);
            SetBkColor(dc,RGB(13,22,30));
            SetTextColor(dc,RGB(131,245,212));
            RECT bounds{0,0,hudW,hudH};
            ExtTextOutW(dc,8,2,ETO_OPAQUE,&bounds,text,UINT(wcslen(text)),nullptr);
            GdiFlush();
            ctx->UpdateSubresource(hud.data.get(),0,nullptr,bits,hudW*4,0);
            SelectObject(dc,prior);
            DeleteObject(font);
            SelectObject(dc,old);
        }
        if(bmp) DeleteObject(bmp);
        if(dc) DeleteDC(dc);
    }
};

// Own composition target. No access to the game's OpenGL context or swap chain.
struct Display {
    com_ptr<IDXGISwapChain2> chain;
    com_ptr<IDCompositionDevice> dcomp;
    com_ptr<IDCompositionTarget> target;
    com_ptr<IDCompositionVisual> visual;
    com_ptr<ID3D11RenderTargetView> view;
    winrt::handle ready;

    Display(Gpu& gpu, HWND window) {
        auto dxgi=gpu.device.as<IDXGIDevice>();
        com_ptr<IDXGIAdapter> adapter;
        check_hresult(dxgi->GetAdapter(adapter.put()));
        com_ptr<IDXGIFactory2> factory;
        check_hresult(adapter->GetParent(__uuidof(IDXGIFactory2),factory.put_void()));
        DXGI_SWAP_CHAIN_DESC1 d{};
        d.Width=gpu.w; d.Height=gpu.h;
        d.Format=Gpu::bgra;
        d.SampleDesc.Count=1;
        d.BufferUsage=DXGI_USAGE_RENDER_TARGET_OUTPUT;
        d.BufferCount=2;
        d.Scaling=DXGI_SCALING_STRETCH;
        d.SwapEffect=DXGI_SWAP_EFFECT_FLIP_SEQUENTIAL;
        d.AlphaMode=DXGI_ALPHA_MODE_PREMULTIPLIED;
        d.Flags=DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT;
        com_ptr<IDXGISwapChain1> temp;
        check_hresult(factory->CreateSwapChainForComposition(gpu.device.get(),&d,nullptr,temp.put()));
        chain=temp.as<IDXGISwapChain2>();
        check_hresult(chain->SetMaximumFrameLatency(1));
        ready.attach(chain->GetFrameLatencyWaitableObject());
        check_bool(bool(ready));
        com_ptr<ID3D11Texture2D> back;
        check_hresult(chain->GetBuffer(0,__uuidof(ID3D11Texture2D),back.put_void()));
        check_hresult(gpu.device->CreateRenderTargetView(back.get(),nullptr,view.put()));
        check_hresult(DCompositionCreateDevice(dxgi.get(),__uuidof(IDCompositionDevice),dcomp.put_void()));
        check_hresult(dcomp->CreateTargetForHwnd(window,TRUE,target.put()));
        check_hresult(dcomp->CreateVisual(visual.put()));
        check_hresult(visual->SetContent(chain.get()));
        check_hresult(target->SetRoot(visual.get()));
        check_hresult(dcomp->Commit());
    }
};
