#include <windows.h>
#include <shellapi.h>
#include <shobjidl.h>
#include <wincodec.h>
#include <dwmapi.h>
#include <d3d11.h>
#include <cmath>
#include <thread>
#include "imgui.h"
#include "imgui_impl_win32.h"
#include "imgui_impl_dx11.h"
#include "mc_installer.hpp"

extern IMGUI_IMPL_API LRESULT ImGui_ImplWin32_WndProcHandler(HWND hWnd, UINT msg, WPARAM wParam, LPARAM lParam);

static ID3D11Device* g_pd3dDevice = nullptr;
static ID3D11DeviceContext* g_pd3dDeviceContext = nullptr;
static IDXGISwapChain* g_pSwapChain = nullptr;
static ID3D11RenderTargetView* g_mainRenderTargetView = nullptr;
static ID3D11ShaderResourceView* g_logoSrv = nullptr;
static int g_logoW = 0, g_logoH = 0;

static bool CreateDeviceD3D(HWND hWnd);
static void CleanupDeviceD3D();
static void CreateRenderTarget();
static void CleanupRenderTarget();
static LRESULT WINAPI WndProc(HWND hWnd, UINT msg, WPARAM wParam, LPARAM lParam);

static std::string Utf8Truncate(const std::string& s, size_t maxChars) {
    size_t chars = 0, i = 0;
    while (i < s.size() && chars < maxChars) {
        unsigned char c = (unsigned char)s[i];
        size_t step = (c < 0x80) ? 1 : ((c & 0xE0) == 0xC0) ? 2 : ((c & 0xF0) == 0xE0) ? 3 : 4;
        if (i + step > s.size()) break;
        i += step;
        chars++;
    }
    return (i < s.size()) ? (s.substr(0, i) + "...") : s;
}

static void LoadLogoTexture() {
    std::vector<BYTE> raw;
    HRSRC hRes = FindResourceW(nullptr, MAKEINTRESOURCEW(101), RT_RCDATA);
    if (hRes) {
        HGLOBAL hMem = LoadResource(nullptr, hRes);
        DWORD sz = SizeofResource(nullptr, hRes);
        void* ptr = hMem ? LockResource(hMem) : nullptr;
        if (ptr && sz > 0) raw.assign((BYTE*)ptr, (BYTE*)ptr + sz);
    }
    if (raw.empty()) {
        fs::path p = InstallerUtils::GetSelfExePath().parent_path() / "logo.png";
        if (!fs::exists(p)) p = "src/logo.png";
        if (fs::exists(p)) {
            std::ifstream in(p, std::ios::binary);
            raw.assign(std::istreambuf_iterator<char>(in), {});
        }
    }
    if (raw.empty()) return;

    IWICImagingFactory* factory = nullptr;
    if (FAILED(CoCreateInstance(CLSID_WICImagingFactory, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&factory)))) return;

    IWICStream* stream = nullptr;
    if (SUCCEEDED(factory->CreateStream(&stream))) {
        if (SUCCEEDED(stream->InitializeFromMemory(raw.data(), (DWORD)raw.size()))) {
            IWICBitmapDecoder* dec = nullptr;
            if (SUCCEEDED(factory->CreateDecoderFromStream(stream, nullptr, WICDecodeMetadataCacheOnDemand, &dec))) {
                IWICBitmapFrameDecode* frame = nullptr;
                if (SUCCEEDED(dec->GetFrame(0, &frame))) {
                    IWICBitmapSource* rgba = nullptr;
                    if (SUCCEEDED(WICConvertBitmapSource(GUID_WICPixelFormat32bppRGBA, frame, &rgba))) {
                        UINT w = 0, h = 0;
                        rgba->GetSize(&w, &h);
                        std::vector<BYTE> px(w * h * 4);
                        if (SUCCEEDED(rgba->CopyPixels(nullptr, w * 4, (UINT)px.size(), px.data()))) {
                            for (size_t i = 0; i < px.size(); i += 4) {
                                int lum = (std::max)({ (int)px[i], (int)px[i + 1], (int)px[i + 2] });
                                if (lum < 14) px[i + 3] = 0;
                                else if (lum < 26) px[i + 3] = (BYTE)((px[i + 3] * (lum - 14)) / 12);
                            }

                            D3D11_TEXTURE2D_DESC td{};
                            td.Width = w;
                            td.Height = h;
                            td.MipLevels = 1;
                            td.ArraySize = 1;
                            td.Format = DXGI_FORMAT_R8G8B8A8_UNORM;
                            td.SampleDesc.Count = 1;
                            td.Usage = D3D11_USAGE_DEFAULT;
                            td.BindFlags = D3D11_BIND_SHADER_RESOURCE;

                            D3D11_SUBRESOURCE_DATA sd{};
                            sd.pSysMem = px.data();
                            sd.SysMemPitch = w * 4;

                            ID3D11Texture2D* tex = nullptr;
                            if (SUCCEEDED(g_pd3dDevice->CreateTexture2D(&td, &sd, &tex))) {
                                D3D11_SHADER_RESOURCE_VIEW_DESC srvd{};
                                srvd.Format = td.Format;
                                srvd.ViewDimension = D3D11_SRV_DIMENSION_TEXTURE2D;
                                srvd.Texture2D.MipLevels = 1;
                                g_pd3dDevice->CreateShaderResourceView(tex, &srvd, &g_logoSrv);
                                tex->Release();
                                g_logoW = (int)w;
                                g_logoH = (int)h;
                            }
                        }
                        rgba->Release();
                    }
                    frame->Release();
                }
                dec->Release();
            }
        }
        stream->Release();
    }
    factory->Release();
}

static std::string PickFolderDialog(HWND owner) {
    std::string out;
    IFileOpenDialog* pfd = nullptr;
    if (SUCCEEDED(CoCreateInstance(CLSID_FileOpenDialog, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&pfd)))) {
        DWORD opts = 0;
        pfd->GetOptions(&opts);
        pfd->SetOptions(opts | FOS_PICKFOLDERS | FOS_FORCEFILESYSTEM);
        pfd->SetTitle(L"Выберите папку установки AlphaVisuals");
        if (SUCCEEDED(pfd->Show(owner))) {
            IShellItem* psi = nullptr;
            if (SUCCEEDED(pfd->GetResult(&psi))) {
                PWSTR pathW = nullptr;
                if (SUCCEEDED(psi->GetDisplayName(SIGDN_FILESYSPATH, &pathW))) {
                    int len = WideCharToMultiByte(CP_UTF8, 0, pathW, -1, nullptr, 0, nullptr, nullptr);
                    if (len > 1) {
                        out.resize(len - 1);
                        WideCharToMultiByte(CP_UTF8, 0, pathW, -1, out.data(), len, nullptr, nullptr);
                    }
                    CoTaskMemFree(pathW);
                }
                psi->Release();
            }
        }
        pfd->Release();
    }
    return out;
}

static bool CustomToggle(const char* id, const char* label, bool* v) {
    ImDrawList* dl = ImGui::GetWindowDrawList();
    ImVec2 p = ImGui::GetCursorScreenPos();
    float h = 18.0f, w = 34.0f;
    ImGui::InvisibleButton(id, ImVec2(w + 8.0f + ImGui::CalcTextSize(label).x, h));
    bool clicked = ImGui::IsItemClicked();
    if (clicked) *v = !(*v);

    ImU32 bg = *v ? IM_COL32(244, 114, 182, 255) : IM_COL32(48, 30, 45, 255);
    dl->AddRectFilled(p, ImVec2(p.x + w, p.y + h), bg, h * 0.5f);
    float knobX = *v ? (p.x + w - h + 3.0f) : (p.x + 3.0f);
    dl->AddCircleFilled(ImVec2(knobX + (h - 6.0f) * 0.5f, p.y + h * 0.5f), (h - 6.0f) * 0.5f, IM_COL32(255, 255, 255, 255));
    dl->AddText(ImVec2(p.x + w + 8.0f, p.y + 1.0f), IM_COL32(235, 220, 232, 255), label);
    return clicked;
}

static void DrawTierSwitcher(bool* isPremium, float width) {
    ImDrawList* dl = ImGui::GetWindowDrawList();
    ImVec2 p = ImGui::GetCursorScreenPos();
    float h = 28.0f;

    dl->AddRectFilled(p, ImVec2(p.x + width, p.y + h), IM_COL32(24, 14, 22, 255), 6.0f);
    dl->AddRect(p, ImVec2(p.x + width, p.y + h), IM_COL32(72, 38, 66, 255), 6.0f);

    float halfW = (width - 6.0f) * 0.5f;
    ImVec2 pFree(p.x + 3.0f, p.y + 3.0f);
    ImVec2 pPrem(p.x + 3.0f + halfW, p.y + 3.0f);

    ImGui::InvisibleButton("##tier_free", ImVec2(halfW, h - 6.0f));
    if (ImGui::IsItemClicked()) *isPremium = false;

    ImGui::SetCursorScreenPos(pPrem);
    ImGui::InvisibleButton("##tier_prem", ImVec2(halfW, h - 6.0f));
    if (ImGui::IsItemClicked()) *isPremium = true;

    ImVec2 activeMin = *isPremium ? pPrem : pFree;
    ImVec2 activeMax(activeMin.x + halfW, activeMin.y + h - 6.0f);
    dl->AddRectFilled(activeMin, activeMax, IM_COL32(244, 114, 182, 70), 5.0f);
    dl->AddRect(activeMin, activeMax, IM_COL32(244, 114, 182, 220), 5.0f);

    ImVec2 fSz = ImGui::CalcTextSize("FREE");
    ImVec2 prSz = ImGui::CalcTextSize("PREMIUM");
    dl->AddText(ImVec2(pFree.x + (halfW - fSz.x) * 0.5f, pFree.y + (h - 6.0f - fSz.y) * 0.5f),
        !*isPremium ? IM_COL32(255, 255, 255, 255) : IM_COL32(160, 130, 152, 255), "FREE");
    dl->AddText(ImVec2(pPrem.x + (halfW - prSz.x) * 0.5f, pPrem.y + (h - 6.0f - prSz.y) * 0.5f),
        *isPremium ? IM_COL32(244, 114, 182, 255) : IM_COL32(160, 130, 152, 255), "PREMIUM");

    ImGui::SetCursorScreenPos(ImVec2(p.x, p.y + h + 8.0f));
}

static bool DrawGradientButton(const char* label, float w, float h, bool disabled) {
    ImDrawList* dl = ImGui::GetWindowDrawList();
    ImVec2 p = ImGui::GetCursorScreenPos();
    ImGui::InvisibleButton(label, ImVec2(w, h));
    bool hovered = !disabled && ImGui::IsItemHovered();
    bool clicked = !disabled && ImGui::IsItemClicked();

    ImU32 cL = disabled ? IM_COL32(58, 38, 54, 255) : (hovered ? IM_COL32(255, 135, 200, 255) : IM_COL32(244, 114, 182, 255));
    ImU32 cR = disabled ? IM_COL32(48, 30, 44, 255) : (hovered ? IM_COL32(215, 65, 148, 255) : IM_COL32(185, 50, 125, 255));

    dl->AddRectFilledMultiColor(p, ImVec2(p.x + w, p.y + h), cL, cR, cR, cL);
    dl->AddRect(p, ImVec2(p.x + w, p.y + h), IM_COL32(255, 195, 228, disabled ? 35 : 130), 6.0f);

    ImVec2 tSz = ImGui::CalcTextSize(label);
    dl->AddText(ImVec2(p.x + (w - tSz.x) * 0.5f, p.y + (h - tSz.y) * 0.5f),
        disabled ? IM_COL32(150, 130, 145, 255) : IM_COL32(255, 255, 255, 255), label);
    return clicked;
}

static void DrawTopTabs(int* tab, float width) {
    const char* names[3] = { "Запуск", "Моды (Modrinth)", "Файлы" };
    ImDrawList* dl = ImGui::GetWindowDrawList();
    ImVec2 p = ImGui::GetCursorScreenPos();
    float h = 26.0f, gap = 6.0f;
    float tw = (width - gap * 2.0f) / 3.0f;

    for (int i = 0; i < 3; i++) {
        ImVec2 tp(p.x + i * (tw + gap), p.y);
        ImGui::SetCursorScreenPos(tp);
        ImGui::PushID(i);
        ImGui::InvisibleButton("##top_tab", ImVec2(tw, h));
        bool hov = ImGui::IsItemHovered();
        if (ImGui::IsItemClicked()) *tab = i;
        ImGui::PopID();

        bool act = (*tab == i);
        if (act) {
            dl->AddRectFilled(tp, ImVec2(tp.x + tw, tp.y + h), IM_COL32(244, 114, 182, 48), 5.0f);
            dl->AddRectFilled(ImVec2(tp.x + 12, tp.y + h - 2), ImVec2(tp.x + tw - 12, tp.y + h), IM_COL32(244, 114, 182, 255), 1.0f);
        } else if (hov) {
            dl->AddRectFilled(tp, ImVec2(tp.x + tw, tp.y + h), IM_COL32(255, 255, 255, 18), 5.0f);
        }
        ImVec2 sz = ImGui::CalcTextSize(names[i]);
        dl->AddText(ImVec2(tp.x + (tw - sz.x) * 0.5f, tp.y + (h - sz.y) * 0.5f),
            act ? IM_COL32(255, 255, 255, 255) : IM_COL32(180, 148, 172, 255), names[i]);
    }
    ImGui::SetCursorScreenPos(ImVec2(p.x, p.y + h + 8.0f));
}

static void ApplyTheme() {
    ImGuiStyle& st = ImGui::GetStyle();
    st.WindowPadding = ImVec2(14, 12);
    st.FrameRounding = 6.0f;
    st.ChildRounding = 8.0f;
    st.GrabRounding = 6.0f;
    st.ScrollbarSize = 6.0f;
    st.ScrollbarRounding = 4.0f;
    st.FramePadding = ImVec2(10, 5);
    st.ItemSpacing = ImVec2(8, 6);

    ImVec4* c = st.Colors;
    c[ImGuiCol_WindowBg]        = ImVec4(0.055f, 0.035f, 0.052f, 1.0f);
    c[ImGuiCol_ChildBg]         = ImVec4(0.090f, 0.058f, 0.086f, 1.0f);
    c[ImGuiCol_Border]          = ImVec4(0.250f, 0.135f, 0.225f, 1.0f);
    c[ImGuiCol_FrameBg]         = ImVec4(0.140f, 0.085f, 0.132f, 1.0f);
    c[ImGuiCol_FrameBgHovered]  = ImVec4(0.195f, 0.115f, 0.180f, 1.0f);
    c[ImGuiCol_FrameBgActive]   = ImVec4(0.245f, 0.140f, 0.225f, 1.0f);
    c[ImGuiCol_Button]          = ImVec4(0.185f, 0.110f, 0.175f, 1.0f);
    c[ImGuiCol_ButtonHovered]   = ImVec4(0.957f, 0.447f, 0.714f, 0.78f);
    c[ImGuiCol_ButtonActive]    = ImVec4(0.957f, 0.447f, 0.714f, 1.0f);
    c[ImGuiCol_SliderGrab]      = ImVec4(0.957f, 0.447f, 0.714f, 1.0f);
    c[ImGuiCol_ScrollbarBg]     = ImVec4(0.080f, 0.050f, 0.075f, 0.5f);
    c[ImGuiCol_ScrollbarGrab]   = ImVec4(0.957f, 0.447f, 0.714f, 0.65f);
    c[ImGuiCol_Text]            = ImVec4(0.975f, 0.945f, 0.970f, 1.0f);
}

int WINAPI wWinMain(HINSTANCE hInstance, HINSTANCE, PWSTR, int) {
    CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);

    HICON hIconBig = (HICON)LoadImageW(hInstance, MAKEINTRESOURCEW(1), IMAGE_ICON, 64, 64, LR_DEFAULTCOLOR);
    HICON hIconSmall = (HICON)LoadImageW(hInstance, MAKEINTRESOURCEW(1), IMAGE_ICON, 16, 16, LR_DEFAULTCOLOR);
    WNDCLASSEXW wc = { sizeof(wc), CS_CLASSDC, WndProc, 0L, 0L, hInstance, hIconBig, LoadCursorW(nullptr, IDC_ARROW), nullptr, nullptr, L"AlphaLoaderWin", hIconSmall };
    RegisterClassExW(&wc);

    int winW = 700, winH = 430;
    int sx = (GetSystemMetrics(SM_CXSCREEN) - winW) / 2;
    int sy = (GetSystemMetrics(SM_CYSCREEN) - winH) / 2;
    HWND hwnd = CreateWindowW(wc.lpszClassName, L"AlphaVisuals", WS_POPUP, sx, sy, winW, winH, nullptr, nullptr, hInstance, nullptr);

    int cornerPref = 2;
    DwmSetWindowAttribute(hwnd, 33, &cornerPref, sizeof(cornerPref));

    if (!CreateDeviceD3D(hwnd)) {
        CleanupDeviceD3D();
        UnregisterClassW(wc.lpszClassName, hInstance);
        CoUninitialize();
        return 1;
    }

    LoadLogoTexture();
    ShowWindow(hwnd, SW_SHOWDEFAULT);
    UpdateWindow(hwnd);

    IMGUI_CHECKVERSION();
    ImGui::CreateContext();
    ImGuiIO& io = ImGui::GetIO();
    io.IniFilename = nullptr;

    ImFontGlyphRangesBuilder builder;
    builder.AddRanges(io.Fonts->GetGlyphRangesCyrillic());
    builder.AddText("•—✓");
    ImVector<ImWchar> ranges;
    builder.BuildRanges(&ranges);
    io.Fonts->AddFontFromFileTTF("C:\\Windows\\Fonts\\seguisb.ttf", 16.0f, nullptr, ranges.Data);

    ApplyTheme();
    ImGui_ImplWin32_Init(hwnd);
    ImGui_ImplDX11_Init(g_pd3dDevice, g_pd3dDeviceContext);

    LoaderConfig cfg;
    McInstaller::LoadConfig(cfg);

    char dirBuf[260] = {};
    char nickBuf[32] = {};
    char keyBuf[64] = {};
    char searchBuf[64] = "";
    strncpy_s(dirBuf, cfg.installDir.c_str(), sizeof(dirBuf) - 1);
    strncpy_s(nickBuf, cfg.username.c_str(), sizeof(nickBuf) - 1);
    strncpy_s(keyBuf, cfg.licenseKey.c_str(), sizeof(keyBuf) - 1);

    int rightTab = 0;
    bool loadedInitialMods = false;
    bool done = false;

    while (!done) {
        MSG msg;
        while (PeekMessage(&msg, nullptr, 0U, 0U, PM_REMOVE)) {
            TranslateMessage(&msg);
            DispatchMessage(&msg);
            if (msg.message == WM_QUIT) done = true;
        }
        if (done) break;

        ImGui_ImplDX11_NewFrame();
        ImGui_ImplWin32_NewFrame();
        ImGui::NewFrame();

        ImGui::SetNextWindowPos(ImVec2(0, 0));
        ImGui::SetNextWindowSize(ImVec2((float)winW, (float)winH));
        ImGui::Begin("AlphaRoot", nullptr, ImGuiWindowFlags_NoDecoration | ImGuiWindowFlags_NoMove);

        ImDrawList* dl = ImGui::GetWindowDrawList();
        dl->AddRectFilledMultiColor(ImVec2(0, 0), ImVec2(280, 140),
            IM_COL32(244, 114, 182, 26), IM_COL32(244, 114, 182, 0),
            IM_COL32(244, 114, 182, 0), IM_COL32(244, 114, 182, 0));
        dl->AddRect(ImVec2(0.5f, 0.5f), ImVec2(winW - 0.5f, winH - 0.5f), IM_COL32(77, 41, 68, 255), 8.0f);

        dl->AddText(ImVec2(16, 11), IM_COL32(244, 114, 182, 255), "ALPHA VISUALS");
        dl->AddText(ImVec2(126, 11), IM_COL32(160, 130, 152, 255),
            McInstaller::installed.load() ? "•  Launcher 1.21.11" : "•  Installer 1.21.11");

        ImVec2 minPos((float)winW - 60, 8);
        ImGui::SetCursorScreenPos(minPos);
        ImGui::InvisibleButton("##min_btn", ImVec2(22, 22));
        if (ImGui::IsItemClicked()) ShowWindow(hwnd, SW_MINIMIZE);
        if (ImGui::IsItemHovered()) dl->AddRectFilled(minPos, ImVec2(minPos.x + 22, minPos.y + 22), IM_COL32(255, 255, 255, 28), 5.0f);
        dl->AddLine(ImVec2(minPos.x + 6, minPos.y + 12), ImVec2(minPos.x + 16, minPos.y + 12), IM_COL32(235, 220, 232, 255), 1.6f);

        ImVec2 clsPos((float)winW - 32, 8);
        ImGui::SetCursorScreenPos(clsPos);
        ImGui::InvisibleButton("##cls_btn", ImVec2(22, 22));
        if (ImGui::IsItemClicked()) done = true;
        if (ImGui::IsItemHovered()) dl->AddRectFilled(clsPos, ImVec2(clsPos.x + 22, clsPos.y + 22), IM_COL32(244, 63, 94, 180), 5.0f);
        dl->AddLine(ImVec2(clsPos.x + 6, clsPos.y + 6), ImVec2(clsPos.x + 16, clsPos.y + 16), IM_COL32(255, 255, 255, 255), 1.6f);
        dl->AddLine(ImVec2(clsPos.x + 16, clsPos.y + 6), ImVec2(clsPos.x + 6, clsPos.y + 16), IM_COL32(255, 255, 255, 255), 1.6f);

        if (ImGui::IsMouseClicked(0)) {
            ImVec2 mp = ImGui::GetMousePos();
            if (mp.y >= 0 && mp.y < 36 && mp.x < (float)winW - 68) {
                ReleaseCapture();
                SendMessageW(hwnd, WM_NCLBUTTONDOWN, HTCAPTION, 0);
            }
        }

        dl->AddLine(ImVec2(14, 36), ImVec2(winW - 14.0f, 36), IM_COL32(66, 36, 60, 255));
        ImGui::SetCursorScreenPos(ImVec2(14, 46));

        bool isInstalled = McInstaller::installed.load();
        bool isBusy = McInstaller::busy.load();

        // ==================== ЛЕВАЯ ПАНЕЛЬ ====================
        ImGui::BeginChild("BrandSide", ImVec2(204, 326), true);
        {
            ImDrawList* bdl = ImGui::GetWindowDrawList();
            ImVec2 bp = ImGui::GetWindowPos();
            bdl->AddRectFilledMultiColor(bp, ImVec2(bp.x + 204, bp.y + 180),
                IM_COL32(244, 114, 182, 34), IM_COL32(168, 85, 247, 18),
                IM_COL32(20, 12, 18, 0), IM_COL32(20, 12, 18, 0));

            if (g_logoSrv != nullptr && g_logoW > 0 && g_logoH > 0) {
                float drawW = 148.0f;
                float drawH = drawW * ((float)g_logoH / (float)g_logoW);
                if (drawH > 130.0f) { drawH = 130.0f; drawW = drawH * ((float)g_logoW / (float)g_logoH); }
                ImGui::SetCursorPos(ImVec2((204.0f - drawW) * 0.5f, 36.0f));
                ImGui::Image((ImTextureID)g_logoSrv, ImVec2(drawW, drawH));
            } else {
                float cx = bp.x + 102.0f, cy = bp.y + 92.0f;
                bdl->AddQuadFilled(ImVec2(cx - 46, cy + 20), ImVec2(cx - 26, cy - 22), ImVec2(cx - 10, cy - 22), ImVec2(cx - 28, cy + 20), IM_COL32(255, 255, 255, 255));
                bdl->AddQuadFilled(ImVec2(cx - 26, cy - 22), ImVec2(cx - 10, cy - 22), ImVec2(cx + 2, cy + 20), ImVec2(cx - 14, cy + 20), IM_COL32(255, 255, 255, 255));
                bdl->AddQuadFilled(ImVec2(cx - 6, cy - 22), ImVec2(cx + 10, cy - 22), ImVec2(cx + 22, cy + 20), ImVec2(cx + 6, cy + 20), IM_COL32(244, 63, 180, 255));
                bdl->AddQuadFilled(ImVec2(cx + 6, cy + 20), ImVec2(cx + 22, cy + 20), ImVec2(cx + 46, cy - 22), ImVec2(cx + 30, cy - 22), IM_COL32(244, 63, 180, 255));
            }

            ImGui::SetCursorPosY(182);
            float tW = ImGui::CalcTextSize("AlphaVisuals").x;
            ImGui::SetCursorPosX((204 - tW) * 0.5f);
            ImGui::PushStyleColor(ImGuiCol_Text, ImVec4(0.957f, 0.447f, 0.714f, 1.0f));
            ImGui::Text("AlphaVisuals");
            ImGui::PopStyleColor();

            const char* verBadge = "1.21.11  •  FABRIC";
            float vbW = ImGui::CalcTextSize(verBadge).x;
            ImVec2 badgeMin(bp.x + (204 - vbW - 18) * 0.5f, bp.y + 208);
            ImVec2 badgeMax(badgeMin.x + vbW + 18, badgeMin.y + 22);
            bdl->AddRectFilled(badgeMin, badgeMax, IM_COL32(38, 22, 35, 255), 11.0f);
            bdl->AddRect(badgeMin, badgeMax, IM_COL32(244, 114, 182, 130), 11.0f);
            bdl->AddText(ImVec2(badgeMin.x + 9, badgeMin.y + 3), IM_COL32(235, 220, 232, 255), verBadge);

            ImVec2 profMin(bp.x + 12, bp.y + 244);
            ImVec2 profMax(bp.x + 192, bp.y + 314);
            bdl->AddRectFilled(profMin, profMax, IM_COL32(24, 14, 22, 255), 6.0f);
            bdl->AddRect(profMin, profMax, IM_COL32(66, 36, 60, 255), 6.0f);
            bdl->AddText(ImVec2(profMin.x + 10, profMin.y + 8), IM_COL32(160, 130, 152, 255), "Редакция:");
            bdl->AddText(ImVec2(profMin.x + 82, profMin.y + 8),
                cfg.isPremium ? IM_COL32(244, 114, 182, 255) : IM_COL32(255, 255, 255, 255),
                cfg.isPremium ? "PREMIUM" : "FREE");
            bdl->AddText(ImVec2(profMin.x + 10, profMin.y + 27), IM_COL32(235, 220, 232, 255),
                ("Ник: " + cfg.username).c_str());
            bdl->AddText(ImVec2(profMin.x + 10, profMin.y + 46), IM_COL32(140, 110, 132, 255),
                ("HWID: " + Security::GetHWID().substr(0, 12) + "...").c_str());
        }
        ImGui::EndChild();

        ImGui::SameLine(0, 10);

        // ==================== ПРАВАЯ РАБОЧАЯ ПАНЕЛЬ ====================
        ImGui::BeginChild("MainSide", ImVec2(458, 326), true);
        if (!isInstalled) {
            ImGui::PushStyleColor(ImGuiCol_Text, ImVec4(0.957f, 0.447f, 0.714f, 1.0f));
            ImGui::Text("Установка клиента 1.21.11");
            ImGui::PopStyleColor();
            ImGui::Separator();
            ImGui::Spacing();

            ImGui::Text("Редакция:");
            DrawTierSwitcher(&cfg.isPremium, 432.0f);

            ImGui::Text("Папка установки:");
            ImGui::SetNextItemWidth(382);
            ImGui::InputText("##dir", dirBuf, sizeof(dirBuf));
            cfg.installDir = dirBuf;
            ImGui::SameLine(0, 6);
            if (ImGui::Button("...", ImVec2(44, 0))) {
                std::string picked = PickFolderDialog(hwnd);
                if (!picked.empty()) {
                    strncpy_s(dirBuf, picked.c_str(), sizeof(dirBuf) - 1);
                    cfg.installDir = dirBuf;
                }
            }

            ImGui::Text("Ник в игре:");
            ImGui::SetNextItemWidth(432);
            ImGui::InputText("##inick", nickBuf, sizeof(nickBuf));
            cfg.username = nickBuf;

            if (cfg.isPremium) {
                ImGui::Text("Ключ лицензии:");
                ImGui::SetNextItemWidth(432);
                ImGui::InputText("##ikey", keyBuf, sizeof(keyBuf), ImGuiInputTextFlags_Password);
                cfg.licenseKey = keyBuf;
            }

            ImGui::Spacing();
            CustomToggle("##sc_toggle", "Создать ярлык AlphaVisuals на Рабочем столе", &cfg.createShortcut);
        } else {
            DrawTopTabs(&rightTab, 432.0f);

            if (rightTab == 0) {
                ImGui::Text("Редакция:");
                DrawTierSwitcher(&cfg.isPremium, 432.0f);

                ImGui::Text("Ник в игре:");
                ImGui::SetNextItemWidth(432);
                ImGui::InputText("##nick", nickBuf, sizeof(nickBuf));
                cfg.username = nickBuf;

                if (cfg.isPremium) {
                    ImGui::Text("Ключ лицензии:");
                    ImGui::SetNextItemWidth(432);
                    ImGui::InputText("##key", keyBuf, sizeof(keyBuf), ImGuiInputTextFlags_Password);
                    cfg.licenseKey = keyBuf;
                }

                ImGui::Spacing();
                ImGui::Text("Оперативная память (RAM): %d MB", cfg.ramMb);
                ImGui::SetNextItemWidth(432);
                ImGui::SliderInt("##ram", &cfg.ramMb, 2048, 12288, "%d MB");
            } else if (rightTab == 1) {
                if (!loadedInitialMods) {
                    loadedInitialMods = true;
                    ModrinthHub::SearchAsync("", cfg.installDir, false);
                }

                ImGui::SetNextItemWidth(346);
                bool enterPressed = ImGui::InputTextWithHint("##mod_search", "Поиск любых модов Modrinth (1.21.11)...",
                    searchBuf, sizeof(searchBuf), ImGuiInputTextFlags_EnterReturnsTrue);
                ImGui::SameLine(0, 6);
                if (ImGui::Button("Найти", ImVec2(80, 0)) || enterPressed) {
                    ModrinthHub::SearchAsync(searchBuf, cfg.installDir, false);
                }

                std::string pendingSlug;
                bool pendingRemove = false;

                ImGui::BeginChild("ModListScroll", ImVec2(432, 232), false);
                {
                    std::lock_guard<std::recursive_mutex> lk(ModrinthHub::mtx);
                    if (ModrinthHub::searching.load() && ModrinthHub::results.empty()) {
                        ImGui::TextDisabled("Загрузка каталога Modrinth...");
                    } else if (ModrinthHub::results.empty()) {
                        ImGui::TextDisabled("Ничего не найдено под Fabric 1.21.11");
                    }

                    bool instBusy = ModrinthHub::installing.load();
                    for (size_t i = 0; i < ModrinthHub::results.size(); i++) {
                        auto& rm = ModrinthHub::results[i];
                        ImGui::PushID((int)i);
                        ImGui::BeginChild("ModCard", ImVec2(420, 48), true,
                            ImGuiWindowFlags_NoScrollbar | ImGuiWindowFlags_NoScrollWithMouse);

                        ImGui::SetCursorPos(ImVec2(10, 7));
                        ImGui::Text("%s", Utf8Truncate(rm.title, 25).c_str());
                        ImGui::SameLine();
                        ImGui::TextDisabled("by %s", Utf8Truncate(rm.author, 13).c_str());

                        ImGui::SetCursorPos(ImVec2(10, 26));
                        ImGui::TextDisabled("%s", Utf8Truncate(rm.desc, 40).c_str());

                        // Ровная кнопка по правому краю и центру высоты (12px сверху, 12px снизу, 10px справа)
                        ImGui::SetCursorPos(ImVec2(318, 12));
                        bool thisBusy = instBusy && (ModrinthHub::activeSlug == rm.slug);
                        if (instBusy) ImGui::BeginDisabled();
                        if (thisBusy) {
                            ImGui::Button("...", ImVec2(92, 24));
                        } else if (rm.installed) {
                            ImGui::PushStyleColor(ImGuiCol_Button, ImVec4(0.32f, 0.14f, 0.24f, 1.0f));
                            if (ImGui::Button("Удалить", ImVec2(92, 24))) {
                                pendingSlug = rm.slug;
                                pendingRemove = true;
                            }
                            ImGui::PopStyleColor();
                        } else {
                            ImGui::PushStyleColor(ImGuiCol_Button, ImVec4(0.957f, 0.447f, 0.714f, 0.85f));
                            if (ImGui::Button("Установить", ImVec2(92, 24))) {
                                pendingSlug = rm.slug;
                                pendingRemove = false;
                            }
                            ImGui::PopStyleColor();
                        }
                        if (instBusy) ImGui::EndDisabled();

                        ImGui::EndChild();
                        ImGui::PopID();
                    }

                    int tot = ModrinthHub::totalHits.load();
                    if ((int)ModrinthHub::results.size() < tot) {
                        ImGui::Spacing();
                        std::string moreLabel = ModrinthHub::searching.load()
                            ? "Загрузка..."
                            : ("Загрузить ещё (" + std::to_string(ModrinthHub::results.size()) + " из " + std::to_string(tot) + ")");
                        if (ModrinthHub::searching.load()) ImGui::BeginDisabled();
                        if (ImGui::Button(moreLabel.c_str(), ImVec2(420, 26))) {
                            ModrinthHub::SearchAsync(searchBuf, cfg.installDir, true);
                        }
                        if (ModrinthHub::searching.load()) ImGui::EndDisabled();
                    }
                }
                ImGui::EndChild();

                if (!pendingSlug.empty()) {
                    ModrinthHub::ToggleInstallAsync(pendingSlug, cfg.installDir, pendingRemove);
                }
            } else {
                ImGui::Text("Папка клиента:");
                ImGui::TextDisabled("%s", cfg.installDir.c_str());
                ImGui::Spacing();
                if (ImGui::Button("Открыть папку игры", ImVec2(210, 28))) {
                    ShellExecuteA(nullptr, "open", cfg.installDir.c_str(), nullptr, nullptr, SW_SHOWDEFAULT);
                }
                if (ImGui::Button("Открыть папку mods", ImVec2(210, 28))) {
                    std::string mods = (fs::path(cfg.installDir) / "mods").string();
                    ShellExecuteA(nullptr, "open", mods.c_str(), nullptr, nullptr, SW_SHOWDEFAULT);
                }
                if (ImGui::Button("Пересоздать ярлык", ImVec2(210, 28))) {
                    InstallerUtils::CreateDesktopShortcut(fs::path(cfg.installDir) / "AlphaVisuals.exe", cfg.installDir, L"AlphaVisuals");
                }
            }
        }
        ImGui::EndChild();

        // ==================== НИЖНИЙ ПРОГРЕСС-БАР + КНОПКА ЗАПУСКА ====================
        float barW = (float)winW - 208;
        float barY = 398.0f;
        float barH = 8.0f;
        float prog = McInstaller::progress.load();
        std::string stText = McInstaller::GetStatus();

        dl->AddText(ImVec2(14, 379), IM_COL32(215, 190, 208, 255), stText.c_str());
        dl->AddRectFilled(ImVec2(14, barY), ImVec2(14 + barW, barY + barH), IM_COL32(36, 22, 34, 255), 4.0f);
        if (prog > 0.01f) {
            float fw = (std::max)(8.0f, barW * prog);
            dl->AddRectFilledMultiColor(ImVec2(14, barY), ImVec2(14 + fw, barY + barH),
                IM_COL32(244, 114, 182, 255), IM_COL32(255, 175, 220, 255),
                IM_COL32(255, 175, 220, 255), IM_COL32(244, 114, 182, 255));
        }

        ImGui::SetCursorScreenPos(ImVec2((float)winW - 180, 380));
        const char* btnText = isInstalled ? "ИГРАТЬ" : "УСТАНОВИТЬ";
        if (DrawGradientButton(btnText, 166, 36, isBusy)) {
            std::thread([cfg, hwnd]() { McInstaller::InstallAndLaunch(cfg, hwnd); }).detach();
        }

        ImGui::End();
        ImGui::Render();

        const float clearCol[4] = { 0.055f, 0.035f, 0.052f, 1.0f };
        g_pd3dDeviceContext->OMSetRenderTargets(1, &g_mainRenderTargetView, nullptr);
        g_pd3dDeviceContext->ClearRenderTargetView(g_mainRenderTargetView, clearCol);
        ImGui_ImplDX11_RenderDrawData(ImGui::GetDrawData());
        g_pSwapChain->Present(1, 0);
    }

    McInstaller::SaveConfig(cfg);
    if (g_logoSrv) { g_logoSrv->Release(); g_logoSrv = nullptr; }
    ImGui_ImplDX11_Shutdown();
    ImGui_ImplWin32_Shutdown();
    ImGui::DestroyContext();
    CleanupDeviceD3D();
    DestroyWindow(hwnd);
    UnregisterClassW(wc.lpszClassName, hInstance);
    CoUninitialize();
    return 0;
}

static bool CreateDeviceD3D(HWND hWnd) {
    DXGI_SWAP_CHAIN_DESC sd{};
    sd.BufferCount = 2;
    sd.BufferDesc.Format = DXGI_FORMAT_R8G8B8A8_UNORM;
    sd.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT;
    sd.OutputWindow = hWnd;
    sd.SampleDesc.Count = 1;
    sd.Windowed = TRUE;
    sd.SwapEffect = DXGI_SWAP_EFFECT_DISCARD;
    D3D_FEATURE_LEVEL fl;
    const D3D_FEATURE_LEVEL levels[2] = { D3D_FEATURE_LEVEL_11_0, D3D_FEATURE_LEVEL_10_0 };
    if (D3D11CreateDeviceAndSwapChain(nullptr, D3D_DRIVER_TYPE_HARDWARE, nullptr, 0, levels, 2,
        D3D11_SDK_VERSION, &sd, &g_pSwapChain, &g_pd3dDevice, &fl, &g_pd3dDeviceContext) != S_OK)
        return false;
    CreateRenderTarget();
    return true;
}

static void CleanupDeviceD3D() {
    CleanupRenderTarget();
    if (g_pSwapChain) { g_pSwapChain->Release(); g_pSwapChain = nullptr; }
    if (g_pd3dDeviceContext) { g_pd3dDeviceContext->Release(); g_pd3dDeviceContext = nullptr; }
    if (g_pd3dDevice) { g_pd3dDevice->Release(); g_pd3dDevice = nullptr; }
}

static void CreateRenderTarget() {
    ID3D11Texture2D* pBackBuffer = nullptr;
    g_pSwapChain->GetBuffer(0, IID_PPV_ARGS(&pBackBuffer));
    if (pBackBuffer) {
        g_pd3dDevice->CreateRenderTargetView(pBackBuffer, nullptr, &g_mainRenderTargetView);
        pBackBuffer->Release();
    }
}

static void CleanupRenderTarget() {
    if (g_mainRenderTargetView) { g_mainRenderTargetView->Release(); g_mainRenderTargetView = nullptr; }
}

static LRESULT WINAPI WndProc(HWND hWnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    if (ImGui_ImplWin32_WndProcHandler(hWnd, msg, wParam, lParam)) return true;
    if (msg == WM_DESTROY) { PostQuitMessage(0); return 0; }
    return DefWindowProcW(hWnd, msg, wParam, lParam);
}