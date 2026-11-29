#pragma once
#include <windows.h>
#include <shlobj.h>
#include <shobjidl.h>
#include <filesystem>
#include <fstream>
#include <string>

namespace fs = std::filesystem;

namespace InstallerUtils {
    inline fs::path GetSelfExePath() {
        wchar_t buf[MAX_PATH] = {};
        GetModuleFileNameW(nullptr, buf, MAX_PATH);
        return fs::path(buf);
    }

    inline fs::path GetDesktopDir() {
        wchar_t buf[MAX_PATH] = {};
        if (SUCCEEDED(SHGetFolderPathW(nullptr, CSIDL_DESKTOPDIRECTORY, nullptr, 0, buf))) {
            return fs::path(buf);
        }
        return {};
    }

    inline fs::path InstallSelfToFolder(const fs::path& installDir) {
        std::error_code ec;
        fs::create_directories(installDir, ec);
        fs::path targetExe = installDir / "AlphaVisuals.exe";
        fs::path selfExe = GetSelfExePath();

        if (!fs::equivalent(selfExe, targetExe, ec)) {
            fs::copy_file(selfExe, targetExe, fs::copy_options::overwrite_existing, ec);
        }
        return targetExe;
    }

    inline bool CreateDesktopShortcut(const fs::path& targetExe, const fs::path& workDir, const std::wstring& name) {
        fs::path desktop = GetDesktopDir();
        if (desktop.empty()) return false;

        fs::path lnkPath = desktop / (name + L".lnk");
        HRESULT hrCo = CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);
        bool ok = false;

        IShellLinkW* psl = nullptr;
        if (SUCCEEDED(CoCreateInstance(CLSID_ShellLink, nullptr, CLSCTX_INPROC_SERVER, IID_IShellLinkW, (void**)&psl))) {
            psl->SetPath(targetExe.wstring().c_str());
            psl->SetWorkingDirectory(workDir.wstring().c_str());
            psl->SetDescription(L"AlphaVisuals 1.21.11 Client");

            IPersistFile* ppf = nullptr;
            if (SUCCEEDED(psl->QueryInterface(IID_IPersistFile, (void**)&ppf))) {
                ok = SUCCEEDED(ppf->Save(lnkPath.wstring().c_str(), TRUE));
                ppf->Release();
            }
            psl->Release();
        }

        if (SUCCEEDED(hrCo)) CoUninitialize();
        return ok;
    }
}