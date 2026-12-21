#pragma once
#include <d3d11.h>
#include <dxgi1_6.h>
#include <dcomp.h>
#include "bin/vertex.h"
#include "bin/flow.h"
#include "bin/refine.h"
#include "bin/global.h"
#include "bin/output.h"
#include "bin/capture.h"

using winrt::com_ptr;
using winrt::check_hresult;
using winrt::check_bool;

struct Texture {
    bool needsMips=false;
    com_ptr<ID3D11Texture2D> data;
    com_ptr<ID3D11RenderTargetView> rtv;
    com_ptr<ID3D11ShaderResourceView> srv;
};

// A fixed-size little-endian packet from InterfaceMask.java. Coordinates
// describe the canvas inside the outer AWT frame, independent of desktop DPI.
struct MaskPacket {
    UINT type{};
    unsigned short left{},top{},right{},bottom{};
    UINT rows[80][4]{};
    bool valid() const { return type==2 && left<right && top<bottom; }
};
static_assert(sizeof(MaskPacket)==1292);

struct Gpu {
    static constexpr auto bgra = DXGI_FORMAT_B8G8R8A8_UNORM;
    com_ptr<ID3D11Device> device;
    com_ptr<ID3D11DeviceContext> ctx;
    com_ptr<ID3D11VertexShader> triangle;
    com_ptr<ID3D11PixelShader> flow, refine, global, output, captureConvert;
    com_ptr<ID3D11SamplerState> sampler;
    com_ptr<ID3D11Buffer> constants, interfaceBuffer;
    struct InterfaceData {
        float originX{}, originY{}, scaleX{}, scaleY{};
        UINT rows[80][4]{};
    };
    Texture older, newer, motion, candidates, reverseMotion, floatInput, dominant;
    bool hdrOutput=false;
    float whiteScale=1.f, peakScale=1.f;
    UINT w=0, h=0;
    struct Settings { float dx, dy, phase, neural, split, colorMode, whiteScale, peakScale; };

    Gpu() {
        D3D_FEATURE_LEVEL wanted = D3D_FEATURE_LEVEL_11_0;
        check_hresult(D3D11CreateDevice(nullptr,D3D_DRIVER_TYPE_HARDWARE,nullptr,
            D3D11_CREATE_DEVICE_BGRA_SUPPORT,&wanted,1,D3D11_SDK_VERSION,device.put(),nullptr,ctx.put()));
        check_hresult(device->CreateVertexShader(vertexCode,sizeof vertexCode,nullptr,triangle.put()));
        check_hresult(device->CreatePixelShader(flowCode,sizeof flowCode,nullptr,flow.put()));
        check_hresult(device->CreatePixelShader(refineCode,sizeof refineCode,nullptr,refine.put()));
        check_hresult(device->CreatePixelShader(globalCode,sizeof globalCode,nullptr,global.put()));
        check_hresult(device->CreatePixelShader(outputCode,sizeof outputCode,nullptr,output.put()));
        check_hresult(device->CreatePixelShader(captureCode,sizeof captureCode,nullptr,captureConvert.put()));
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
        b.ByteWidth=sizeof(InterfaceData);
        check_hresult(device->CreateBuffer(&b,nullptr,interfaceBuffer.put()));
        auto hud=interfaceBuffer.get();
        ctx->PSSetConstantBuffers(1,1,&hud);
        ctx->IASetPrimitiveTopology(D3D11_PRIMITIVE_TOPOLOGY_TRIANGLELIST);
        ctx->VSSetShader(triangle.get(),nullptr,0);
        auto ss=sampler.get();
        ctx->PSSetSamplers(0,1,&ss);
        auto cb=constants.get();
        ctx->PSSetConstantBuffers(0,1,&cb);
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

    void resize(UINT width, UINT height, bool floating=false) {
        w=width; h=height;
        InterfaceData blank{};
        ctx->UpdateSubresource(interfaceBuffer.get(),0,nullptr,&blank,0,0);
        older=texture(w,h,bgra,6);
        newer=texture(w,h,bgra,6);
        if(floating) floatInput=texture(w,h,DXGI_FORMAT_R16G16B16A16_FLOAT);
        else floatInput={};
        candidates=texture((w+7)/8,(h+7)/8,DXGI_FORMAT_R16G16B16A16_FLOAT);
        motion=texture((w+7)/8,(h+7)/8,DXGI_FORMAT_R16G16B16A16_FLOAT);
        reverseMotion=texture((w+7)/8,(h+7)/8,DXGI_FORMAT_R16G16B16A16_FLOAT);
        dominant=texture(1,1,DXGI_FORMAT_R16G16B16A16_FLOAT);
    }

    void protect(const MaskPacket& packet, RECT frame, RECT capture) {
        if(!packet.valid()) return;
        float dx=float(frame.right-frame.left)/65535.f;
        float dy=float(frame.bottom-frame.top)/65535.f;
        if(dx<=0 || dy<=0) return;
        InterfaceData data{};
        data.originX=(frame.left-capture.left+dx*packet.left)/w;
        data.originY=(frame.top-capture.top+dy*packet.top)/h;
        data.scaleX=w/(dx*(packet.right-packet.left));
        data.scaleY=h/(dy*(packet.bottom-packet.top));
        memcpy(data.rows,packet.rows,sizeof data.rows);
        ctx->UpdateSubresource(interfaceBuffer.get(),0,nullptr,&data,0,0);
    }

    void renderPass(ID3D11RenderTargetView* dst, ID3D11PixelShader* shader,
                    ID3D11ShaderResourceView* vectors, float phase, float neural, bool split, bool reverse=false) {
        bool estimate=shader!=output.get();
        Settings config{1.f/w,1.f/h,phase,neural,split?1.f:0.f,hdrOutput?1.f:0.f,whiteScale,peakScale};
        ctx->UpdateSubresource(constants.get(),0,nullptr,&config,0,0);
        D3D11_VIEWPORT vp{0,0,float(shader==global.get()?1:estimate?(w+7)/8:w),float(shader==global.get()?1:estimate?(h+7)/8:h),0,1};
        ctx->RSSetViewports(1,&vp);
        ctx->OMSetRenderTargets(1,&dst,nullptr);
        ctx->PSSetShader(shader,nullptr,0);
        ID3D11ShaderResourceView* inputs[]={reverse?newer.srv.get():older.srv.get(),
            reverse?older.srv.get():newer.srv.get(),vectors,estimate?nullptr:reverseMotion.srv.get(),
            shader==refine.get()?dominant.srv.get():nullptr};
        ctx->PSSetShaderResources(0,5,inputs);
        ctx->Draw(3,0);
        ID3D11ShaderResourceView* clear[5]{};
        ctx->PSSetShaderResources(0,5,clear);
        ctx->OMSetRenderTargets(0,nullptr,nullptr);
    }

    void convertCapture(int mode) {
        Settings config{1.f/w,1.f/h,1,0,0,float(mode),whiteScale,peakScale};
        ctx->UpdateSubresource(constants.get(),0,nullptr,&config,0,0);
        D3D11_VIEWPORT vp{0,0,float(w),float(h),0,1};
        ctx->RSSetViewports(1,&vp);
        auto dst=newer.rtv.get();
        ctx->OMSetRenderTargets(1,&dst,nullptr);
        ctx->PSSetShader(captureConvert.get(),nullptr,0);
        auto source=floatInput.srv.get();
        ctx->PSSetShaderResources(0,1,&source);
        ctx->Draw(3,0);
        ID3D11ShaderResourceView* clear=nullptr;
        ctx->PSSetShaderResources(0,1,&clear);
        ctx->OMSetRenderTargets(0,nullptr,nullptr);
    }

    void draw(ID3D11RenderTargetView* dst, float phase, float neural, bool split=false) {
        renderPass(dst,output.get(),motion.srv.get(),phase,neural,split);
    }

    void estimateMotion() {
        // The neural-only path and full-rate passthrough sample level zero.
        for(Texture* input : {&older, &newer}) {
            if(input->needsMips) {
                ctx->GenerateMips(input->srv.get());
                input->needsMips=false;
            }
        }
        renderPass(candidates.rtv.get(),flow.get(),nullptr,1,0,false);
        renderPass(dominant.rtv.get(),global.get(),candidates.srv.get(),1,0,false);
        renderPass(motion.rtv.get(),refine.get(),candidates.srv.get(),1,0,false);
        renderPass(candidates.rtv.get(),flow.get(),nullptr,1,0,false,true);
        renderPass(dominant.rtv.get(),global.get(),candidates.srv.get(),1,0,false,true);
        renderPass(reverseMotion.rtv.get(),refine.get(),candidates.srv.get(),1,0,false,true);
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
    bool hdr=false;

    Display(Gpu& gpu, HWND window, bool requestHdr=false) {
        auto dxgi=gpu.device.as<IDXGIDevice>();
        com_ptr<IDXGIAdapter> adapter;
        check_hresult(dxgi->GetAdapter(adapter.put()));
        com_ptr<IDXGIFactory2> factory;
        check_hresult(adapter->GetParent(__uuidof(IDXGIFactory2),factory.put_void()));
        DXGI_SWAP_CHAIN_DESC1 d{};
        d.Width=gpu.w; d.Height=gpu.h;
        d.Format=requestHdr?DXGI_FORMAT_R16G16B16A16_FLOAT:Gpu::bgra;
        d.SampleDesc.Count=1;
        d.BufferUsage=DXGI_USAGE_RENDER_TARGET_OUTPUT;
        d.BufferCount=2;
        d.Scaling=DXGI_SCALING_STRETCH;
        d.SwapEffect=DXGI_SWAP_EFFECT_FLIP_SEQUENTIAL;
        d.AlphaMode=DXGI_ALPHA_MODE_PREMULTIPLIED;
        d.Flags=DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT;
        com_ptr<IDXGISwapChain1> temp;
        HRESULT result=factory->CreateSwapChainForComposition(gpu.device.get(),&d,nullptr,temp.put());
        if(requestHdr && SUCCEEDED(result)) {
            auto advanced=temp.try_as<IDXGISwapChain3>();
            hdr=advanced && SUCCEEDED(advanced->SetColorSpace1(DXGI_COLOR_SPACE_RGB_FULL_G10_NONE_P709));
        }
        if(requestHdr && !hdr) {
            temp=nullptr;
            d.Format=Gpu::bgra;
            result=factory->CreateSwapChainForComposition(gpu.device.get(),&d,nullptr,temp.put());
        }
        check_hresult(result);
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
