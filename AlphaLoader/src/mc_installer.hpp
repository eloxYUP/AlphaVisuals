#pragma once
#include "net_client.hpp"
#include "security.hpp"
#include "installer_utils.hpp"
#include <nlohmann/json.hpp>
#include <algorithm>
#include <cctype>
#include <filesystem>
#include <fstream>
#include <atomic>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace fs = std::filesystem;
using json = nlohmann::json;

inline const std::string SERVER_BASE = "http://node1.waifly.com:25129";

struct ModEntry {
    std::string displayName;
    std::string modrinthSlug;
    bool selected;
};

struct LoaderConfig {
    std::string installDir = "C:\\AlphaVisuals";
    std::string username = "Player";
    std::string licenseKey = "";
    bool isPremium = false;
    bool createShortcut = true;
    int ramMb = 4096;
    std::vector<ModEntry> mods = {
        {"Fabric API (база)", "fabric-api", true},
        {"Sodium (FPS x3)", "sodium", true},
        {"Lithium (Оптимизация)", "lithium", true},
        {"Iris Shaders (Шейдеры)", "iris", false},
        {"Mod Menu", "modmenu", false}
    };
};

struct RemoteMod {
    std::string slug;
    std::string title;
    std::string author;
    std::string desc;
    int downloads = 0;
    bool installed = false;
    std::string installedFile;
};

namespace McInstaller {
    inline std::atomic<float> progress{0.0f};
    inline std::atomic<bool> busy{false};
    inline std::atomic<bool> installed{false};
    inline std::mutex statusMutex;
    inline std::string statusText = "Готов к установке";

    inline void SetStatus(const std::string& msg, float prog) {
        std::lock_guard<std::mutex> lk(statusMutex);
        statusText = msg;
        progress.store(prog);
    }

    inline std::string GetStatus() {
        std::lock_guard<std::mutex> lk(statusMutex);
        return statusText;
    }
}

namespace ModrinthHub {
    inline std::recursive_mutex mtx;
    inline std::vector<RemoteMod> results;
    inline std::atomic<int> totalHits{0};
    inline std::atomic<bool> searching{false};
    inline std::atomic<bool> installing{false};
    inline std::string activeSlug;

    inline std::string FindInstalledFilename(const fs::path& modsDir, const std::string& slug) {
        std::error_code ec;
        if (!fs::exists(modsDir, ec)) return "";
        fs::path meta = modsDir / ".av_mods.json";
        if (fs::exists(meta, ec)) {
            try {
                std::ifstream in(meta);
                auto j = json::parse(in);
                if (j.contains(slug)) {
                    std::string fn = j[slug];
                    if (fs::exists(modsDir / fn, ec)) return fn;
                }
            } catch (...) {}
        }
        std::string lowSlug = slug;
        for (char& ch : lowSlug) ch = (char)std::tolower((unsigned char)ch);
        for (auto& p : fs::directory_iterator(modsDir, ec)) {
            if (!p.is_regular_file()) continue;
            std::string fn = p.path().filename().string();
            std::string lowFn = fn;
            for (char& ch : lowFn) ch = (char)std::tolower((unsigned char)ch);
            if (lowFn.find(lowSlug) != std::string::npos) return fn;
        }
        return "";
    }

    inline void SaveModRecord(const fs::path& modsDir, const std::string& slug, const std::string& filename) {
        std::error_code ec;
        fs::create_directories(modsDir, ec);
        fs::path meta = modsDir / ".av_mods.json";
        json j = json::object();
        if (fs::exists(meta, ec)) {
            try { std::ifstream in(meta); j = json::parse(in); } catch (...) {}
        }
        if (filename.empty()) j.erase(slug);
        else j[slug] = filename;
        std::ofstream out(meta);
        out << j.dump(2);
    }

    inline void SearchAsync(const std::string& query, const std::string& installDir, bool append = false) {
        if (searching.load()) return;
        searching.store(true);

        int offset = 0;
        if (append) {
            std::lock_guard<std::recursive_mutex> lk(mtx);
            offset = (int)results.size();
        }

        std::thread([query, installDir, append, offset]() {
            fs::path modsDir = fs::path(installDir) / "mods";
            std::string facets = Net::UrlEncode("[[\"categories:fabric\"],[\"versions:1.21.11\"],[\"project_type:mod\"]]");
            std::string url = "https://api.modrinth.com/v2/search?limit=30&offset=" + std::to_string(offset)
                + "&index=downloads&facets=" + facets;
            if (!query.empty()) url += "&query=" + Net::UrlEncode(query);

            std::string raw = Net::HttpGet(url);
            std::vector<RemoteMod> list;
            int total = 0;
            try {
                auto j = json::parse(raw);
                total = j.value("total_hits", 0);
                for (auto& h : j["hits"]) {
                    RemoteMod rm;
                    rm.slug = h.value("slug", "");
                    rm.title = h.value("title", rm.slug);
                    rm.author = h.value("author", "");
                    rm.desc = h.value("description", "");
                    rm.downloads = h.value("downloads", 0);
                    rm.installedFile = FindInstalledFilename(modsDir, rm.slug);
                    rm.installed = !rm.installedFile.empty();
                    list.push_back(std::move(rm));
                }
            } catch (...) {}

            {
                std::lock_guard<std::recursive_mutex> lk(mtx);
                totalHits.store(total);
                if (!append) {
                    results = std::move(list);
                } else {
                    for (auto& item : list) {
                        bool dup = false;
                        for (auto& ex : results) {
                            if (ex.slug == item.slug) { dup = true; break; }
                        }
                        if (!dup) results.push_back(std::move(item));
                    }
                }
            }
            searching.store(false);
        }).detach();
    }

    inline void ToggleInstallAsync(const std::string& slug, const std::string& installDir, bool remove) {
        if (installing.load()) return;
        installing.store(true);
        {
            std::lock_guard<std::recursive_mutex> lk(mtx);
            activeSlug = slug;
        }
        std::thread([slug, installDir, remove]() {
            fs::path modsDir = fs::path(installDir) / "mods";
            std::error_code ec;
            fs::create_directories(modsDir, ec);

            if (remove) {
                McInstaller::SetStatus("Удаление мода " + slug + "...", 0.5f);
                std::string fn = FindInstalledFilename(modsDir, slug);
                if (!fn.empty()) fs::remove(modsDir / fn, ec);
                SaveModRecord(modsDir, slug, "");
                {
                    std::lock_guard<std::recursive_mutex> lk(mtx);
                    for (auto& r : results) if (r.slug == slug) { r.installed = false; r.installedFile.clear(); }
                }
                McInstaller::SetStatus("Мод удалён", 0.0f);
            } else {
                McInstaller::SetStatus("Скачивание мода " + slug + "...", 0.45f);
                std::string api = "https://api.modrinth.com/v2/project/" + slug
                    + "/version?loaders=%5B%22fabric%22%5D&game_versions=%5B%221.21.11%22%5D";
                std::string resp = Net::HttpGet(api);
                bool ok = false;
                try {
                    auto arr = json::parse(resp);
                    if (arr.is_array() && !arr.empty()) {
                        auto& files = arr[0]["files"];
                        if (files.is_array() && !files.empty()) {
                            json chosen = files[0];
                            for (auto& f : files) {
                                std::string fn = f.value("filename", "");
                                if (f.value("primary", false) && fn.ends_with(".jar")) {
                                    chosen = f;
                                    break;
                                }
                            }
                            std::string fname = chosen["filename"];
                            size_t sz = chosen.value("size", (size_t)0);
                            if (Net::DownloadFile(chosen["url"], modsDir / fname, sz, true)) {
                                SaveModRecord(modsDir, slug, fname);
                                std::lock_guard<std::recursive_mutex> lk(mtx);
                                for (auto& r : results) if (r.slug == slug) { r.installed = true; r.installedFile = fname; }
                                ok = true;
                            }
                        }
                    }
                } catch (...) {}
                McInstaller::SetStatus(ok ? ("Установлен: " + slug) : ("Ошибка скачивания: " + slug), 0.0f);
            }

            {
                std::lock_guard<std::recursive_mutex> lk(mtx);
                activeSlug.clear();
            }
            installing.store(false);
        }).detach();
    }
}

namespace McInstaller {
    inline fs::path GetMarkerPath() {
        char* appData = nullptr;
        size_t len = 0;
        _dupenv_s(&appData, &len, "LOCALAPPDATA");
        fs::path dir = appData ? fs::path(appData) / "AlphaVisuals" : fs::path("C:\\AlphaVisuals");
        if (appData) free(appData);
        return dir / "launcher_config.json";
    }

    inline void SaveConfig(const LoaderConfig& cfg) {
        try {
            fs::path mp = GetMarkerPath();
            fs::create_directories(mp.parent_path());
            json j;
            j["installDir"] = cfg.installDir;
            j["username"] = cfg.username;
            j["licenseKey"] = cfg.licenseKey;
            j["isPremium"] = cfg.isPremium;
            j["ramMb"] = cfg.ramMb;
            j["installed"] = installed.load();
            std::ofstream out(mp);
            out << j.dump(2);
        } catch (...) {}
    }

    inline void LoadConfig(LoaderConfig& cfg) {
        try {
            fs::path selfDir = InstallerUtils::GetSelfExePath().parent_path();
            if (fs::exists(selfDir / "versions" / "1.21.11" / "1.21.11.jar")) {
                cfg.installDir = selfDir.string();
                installed.store(true);
                SetStatus("Готов к запуску", 0.0f);
            }

            fs::path mp = GetMarkerPath();
            if (fs::exists(mp)) {
                std::ifstream in(mp);
                auto j = json::parse(in);
                if (j.contains("installDir")) cfg.installDir = j["installDir"];
                if (j.contains("username")) cfg.username = j["username"];
                if (j.contains("licenseKey")) cfg.licenseKey = j["licenseKey"];
                if (j.contains("isPremium")) cfg.isPremium = j["isPremium"];
                if (j.contains("ramMb")) cfg.ramMb = j["ramMb"];
                if (j.value("installed", false)) {
                    installed.store(true);
                    SetStatus("Готов к запуску", 0.0f);
                }
            }
        } catch (...) {}
    }

    inline fs::path FindJavaw(const fs::path& runtimeDir) {
        if (!fs::exists(runtimeDir)) return {};
        for (auto& p : fs::recursive_directory_iterator(runtimeDir)) {
            if (p.is_regular_file() && p.path().filename() == "javaw.exe") return p.path();
        }
        return {};
    }

    inline fs::path EnsureJava21(const fs::path& root) {
        fs::path runtimeDir = root / "runtime";
        fs::path existing = FindJavaw(runtimeDir);
        if (!existing.empty()) return existing;

        SetStatus("Скачивание Java 21...", 0.08f);
        fs::create_directories(runtimeDir);
        fs::path zipPath = runtimeDir / "jre21.zip";

        std::string javaUrl = "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jre/hotspot/normal/eclipse";
        if (!Net::DownloadFile(javaUrl, zipPath)) return {};

        SetStatus("Распаковка Java 21...", 0.14f);
        std::string cmd = "tar.exe -xf \"" + zipPath.string() + "\" -C \"" + runtimeDir.string() + "\"";
        STARTUPINFOA si{ sizeof(si) };
        si.dwFlags = STARTF_USESHOWWINDOW;
        si.wShowWindow = SW_HIDE;
        PROCESS_INFORMATION pi{};
        if (CreateProcessA(nullptr, cmd.data(), nullptr, nullptr, FALSE, CREATE_NO_WINDOW, nullptr, nullptr, &si, &pi)) {
            WaitForSingleObject(pi.hProcess, 120000);
            CloseHandle(pi.hProcess);
            CloseHandle(pi.hThread);
        }
        std::error_code ec;
        fs::remove(zipPath, ec);
        return FindJavaw(runtimeDir);
    }

    inline void DownloadModrinthMod(const std::string& slug, const fs::path& modsDir) {
        std::string api = "https://api.modrinth.com/v2/project/" + slug
            + "/version?loaders=%5B%22fabric%22%5D&game_versions=%5B%221.21.11%22%5D";
        std::string resp = Net::HttpGet(api);
        if (resp.empty()) return;

        try {
            auto arr = json::parse(resp);
            if (!arr.is_array() || arr.empty()) return;
            auto& files = arr[0]["files"];
            if (files.is_array() && !files.empty()) {
                std::string fname = files[0]["filename"];
                size_t sz = files[0].value("size", (size_t)0);
                if (Net::DownloadFile(files[0]["url"], modsDir / fname, sz)) {
                    ModrinthHub::SaveModRecord(modsDir, slug, fname);
                }
            }
        } catch (...) {}
    }

    inline std::string MavenToPath(const std::string& name) {
        auto c1 = name.find(':');
        auto c2 = name.find(':', c1 + 1);
        std::string group = name.substr(0, c1);
        std::string artifact = name.substr(c1 + 1, c2 - c1 - 1);
        std::string version = name.substr(c2 + 1);
        for (char& ch : group) if (ch == '.') ch = '/';
        return group + "/" + artifact + "/" + version + "/" + artifact + "-" + version + ".jar";
    }

    inline void DownloadAllAssetsFast(const fs::path& assetsDir, const json& objects) {
        struct AssetTask { std::string sub, hash; size_t size; };
        std::vector<AssetTask> tasks;
        tasks.reserve(objects.size());

        std::error_code ec;
        for (auto it = objects.begin(); it != objects.end(); ++it) {
            std::string hash = it.value()["hash"];
            size_t sz = it.value().value("size", (size_t)0);
            std::string sub = hash.substr(0, 2);
            fs::path p = assetsDir / "objects" / sub / hash;
            if (fs::exists(p, ec)) {
                auto fsz = fs::file_size(p, ec);
                if (!ec && fsz > 0 && (sz == 0 || fsz == sz)) continue;
            }
            tasks.push_back({sub, hash, sz});
        }

        if (tasks.empty()) return;

        std::atomic<size_t> nextIdx{0};
        std::atomic<size_t> done{0};
        size_t total = tasks.size();
        const int numThreads = 6;
        std::vector<std::thread> workers;

        for (int t = 0; t < numThreads; t++) {
            workers.emplace_back([&]() {
                HINTERNET hSession = WinHttpOpen(L"AlphaLoader/1.0", WINHTTP_ACCESS_TYPE_DEFAULT_PROXY, nullptr, nullptr, 0);
                HINTERNET hConnect = hSession ? WinHttpConnect(hSession, L"resources.download.minecraft.net", INTERNET_DEFAULT_HTTPS_PORT, 0) : nullptr;
                while (hConnect) {
                    size_t i = nextIdx.fetch_add(1);
                    if (i >= total) break;
                    auto& item = tasks[i];
                    std::wstring wpath = Net::ToWide("/" + item.sub + "/" + item.hash);
                    fs::path dest = assetsDir / "objects" / item.sub / item.hash;
                    Net::DownloadUsingConnection(hConnect, wpath, true, dest, item.size);
                    size_t d = done.fetch_add(1) + 1;
                    if (d % 25 == 0 || d == total) {
                        SetStatus("Скачивание ресурсов: " + std::to_string(d) + "/" + std::to_string(total),
                                  0.52f + 0.34f * ((float)d / (float)total));
                    }
                }
                if (hConnect) WinHttpCloseHandle(hConnect);
                if (hSession) WinHttpCloseHandle(hSession);
            });
        }
        for (auto& w : workers) w.join();
    }

    inline void InstallAndLaunch(LoaderConfig cfg, HWND mainHwnd) {
        busy.store(true);
        try {
            if (Security::IsDebuggerDetected()) {
                SetStatus("Ошибка безопасности: отладчик!", 0.0f);
                busy.store(false);
                return;
            }

            fs::path root = fs::path(cfg.installDir);
            std::error_code ec;
            fs::create_directories(root / "cache", ec);
            if (ec) {
                root = GetMarkerPath().parent_path() / "game";
                cfg.installDir = root.string();
                fs::create_directories(root / "cache", ec);
            }

            fs::path libsDir = root / "libraries";
            fs::path assetsDir = root / "assets";
            fs::path modsDir = root / "mods";
            fs::path cacheDir = root / "cache";
            fs::create_directories(modsDir, ec);

            SetStatus("Установка файлов AlphaVisuals...", 0.03f);
            fs::path installedExe = InstallerUtils::InstallSelfToFolder(root);
            if (!installed.load() && cfg.createShortcut) {
                InstallerUtils::CreateDesktopShortcut(installedExe, root, L"AlphaVisuals");
            }

            fs::path bootJar = cacheDir / "alpha-boot.jar";
            fs::path corePak = cacheDir / "core.pak";
            std::string aesKey = "7a91e4c0b38f52d1a649e073c8b215f4902e7d6c5a18b4f3e20961d7c4a583b2";

            if (cfg.isPremium) {
                SetStatus("Проверка лицензии Premium (HWID)...", 0.05f);
                if (cfg.licenseKey.empty()) {
                    SetStatus("Введите ключ доступа для Premium!", 0.0f);
                    busy.store(false);
                    return;
                }
                json authReq;
                authReq["premium"] = true;
                authReq["key"] = cfg.licenseKey;
                authReq["hwid"] = Security::GetHWID();
                std::string respRaw = Net::HttpPost(SERVER_BASE + "/api/auth", authReq.dump());
                if (respRaw.empty()) {
                    SetStatus("Сервер авторизации недоступен!", 0.0f);
                    busy.store(false);
                    return;
                }
                auto resp = json::parse(respRaw);
                if (!resp.value("ok", false)) {
                    SetStatus(resp.value("error", "Доступ запрещён!"), 0.0f);
                    busy.store(false);
                    return;
                }
                aesKey = resp.value("aesKey", aesKey);
                std::string tok = resp.value("token", "");

                SetStatus("Скачивание Premium-сборки...", 0.07f);
                Net::DownloadFile(SERVER_BASE + "/files/alpha-boot.jar", bootJar, 0, true);
                if (!Net::DownloadFile(SERVER_BASE + "/files/premium.pak?token=" + tok, corePak, 0, true)) {
                    SetStatus("Ошибка загрузки Premium-пакета!", 0.0f);
                    busy.store(false);
                    return;
                }
            } else {
                SetStatus("Загрузка AlphaVisuals Free...", 0.06f);
                Net::DownloadFile(SERVER_BASE + "/files/alpha-boot.jar", bootJar, 0, true);
                Net::DownloadFile(SERVER_BASE + "/files/free.pak", corePak, 0, true);
            }

            fs::path selfDir = InstallerUtils::GetSelfExePath().parent_path();
            if (!fs::exists(bootJar) && fs::exists(selfDir / "alpha-boot.jar"))
                fs::copy_file(selfDir / "alpha-boot.jar", bootJar, fs::copy_options::overwrite_existing);
            if (!fs::exists(corePak) && fs::exists(selfDir / "core.pak"))
                fs::copy_file(selfDir / "core.pak", corePak, fs::copy_options::overwrite_existing);

            if (!fs::exists(bootJar) || !fs::exists(corePak)) {
                SetStatus("Загрузите alpha-boot.jar и free.pak на сервер!", 0.0f);
                busy.store(false);
                return;
            }

            fs::path javaw = EnsureJava21(root);
            if (javaw.empty()) {
                SetStatus("Ошибка установки Java 21!", 0.0f);
                busy.store(false);
                return;
            }

            SetStatus("Загрузка данных Minecraft 1.21.11...", 0.18f);
            auto manifest = json::parse(Net::HttpGet("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"));
            std::string versionUrl;
            for (auto& v : manifest["versions"]) {
                if (v["id"] == "1.21.11") { versionUrl = v["url"]; break; }
            }
            if (versionUrl.empty()) {
                SetStatus("Версия 1.21.11 не найдена!", 0.0f);
                busy.store(false);
                return;
            }

            auto mcJson = json::parse(Net::HttpGet(versionUrl));
            fs::path clientJar = root / "versions" / "1.21.11" / "1.21.11.jar";
            SetStatus("Скачивание Minecraft 1.21.11...", 0.24f);
            size_t clientSize = mcJson["downloads"]["client"].value("size", (size_t)0);
            if (!Net::DownloadFile(mcJson["downloads"]["client"]["url"], clientJar, clientSize)) {
                SetStatus("Ошибка скачивания client.jar!", 0.0f);
                busy.store(false);
                return;
            }

            std::vector<fs::path> classpath;

            SetStatus("Установка Fabric 1.21.11...", 0.34f);
            auto fabricLoaders = json::parse(Net::HttpGet("https://meta.fabricmc.net/v2/versions/loader/1.21.11"));
            std::string loaderVer = fabricLoaders[0]["loader"]["version"];
            auto fabricProfile = json::parse(Net::HttpGet("https://meta.fabricmc.net/v2/versions/loader/1.21.11/" + loaderVer + "/profile/json"));
            for (auto& flib : fabricProfile["libraries"]) {
                std::string rel = MavenToPath(flib["name"]);
                std::string baseUrl = flib.value("url", "https://maven.fabricmc.net/");
                fs::path p = libsDir / rel;
                Net::DownloadFile(baseUrl + rel, p);
                classpath.push_back(p);
            }

            SetStatus("Скачивание библиотек Minecraft...", 0.42f);
            for (auto& lib : mcJson["libraries"]) {
                if (lib.contains("rules")) {
                    bool allow = false;
                    for (auto& r : lib["rules"]) {
                        bool osMatch = !r.contains("os") || (r["os"]["name"] == "windows");
                        if (osMatch) allow = (r["action"] == "allow");
                    }
                    if (!allow) continue;
                }
                if (lib.contains("downloads") && lib["downloads"].contains("artifact")) {
                    auto& art = lib["downloads"]["artifact"];
                    fs::path p = libsDir / art["path"].get<std::string>();
                    size_t libSize = art.value("size", (size_t)0);
                    Net::DownloadFile(art["url"], p, libSize);
                    classpath.push_back(p);
                }
            }
            classpath.push_back(clientJar);

            SetStatus("Проверка ресурсов игры...", 0.52f);
            std::string assetIndexId = mcJson["assetIndex"]["id"];
            fs::path assetIndexPath = assetsDir / "indexes" / (assetIndexId + ".json");
            size_t idxSize = mcJson["assetIndex"].value("size", (size_t)0);
            Net::DownloadFile(mcJson["assetIndex"]["url"], assetIndexPath, idxSize);

            std::ifstream aif(assetIndexPath);
            auto assetJson = json::parse(aif);
            DownloadAllAssetsFast(assetsDir, assetJson["objects"]);

            if (!installed.load()) {
                SetStatus("Установка базовых модов 1.21.11...", 0.90f);
                for (auto& m : cfg.mods) {
                    if (m.selected) DownloadModrinthMod(m.modrinthSlug, modsDir);
                }
            }

            installed.store(true);
            SaveConfig(cfg);

            SetStatus("Запуск клиента...", 0.96f);
            std::string cpStr;
            for (size_t i = 0; i < classpath.size(); i++) {
                cpStr += classpath[i].string();
                if (i + 1 < classpath.size()) cpStr += ";";
            }

            std::string extraModFlag = "--add-opens java.base/java.net=ALL-UNNAMED -Dfabric.addMods=\""
                + bootJar.string() + "\" -Dalpha.pak=\"" + corePak.string() + "\" ";

            std::string mainClass = fabricProfile["mainClass"];
            std::string cmd = "\"" + javaw.string() + "\" -Xmx" + std::to_string(cfg.ramMb) + "M "
                + extraModFlag
                + "-cp \"" + cpStr + "\" "
                + mainClass + " "
                + "--username \"" + cfg.username + "\" "
                + "--version \"1.21.11-fabric\" "
                + "--gameDir \"" + root.string() + "\" "
                + "--assetsDir \"" + assetsDir.string() + "\" "
                + "--assetIndex \"" + assetIndexId + "\" "
                + "--uuid \"00000000-0000-0000-0000-000000000000\" "
                + "--accessToken \"0\" "
                + "--userType \"legacy\"";

            SECURITY_ATTRIBUTES sa{ sizeof(sa), nullptr, TRUE };
            HANDLE hReadPipe = nullptr, hWritePipe = nullptr;
            CreatePipe(&hReadPipe, &hWritePipe, &sa, 0);
            SetHandleInformation(hWritePipe, HANDLE_FLAG_INHERIT, 0);

            STARTUPINFOA si{ sizeof(si) };
            si.dwFlags = STARTF_USESTDHANDLES;
            si.hStdInput = hReadPipe;
            si.hStdOutput = GetStdHandle(STD_OUTPUT_HANDLE);
            si.hStdError = GetStdHandle(STD_ERROR_HANDLE);

            PROCESS_INFORMATION pi{};
            if (CreateProcessA(nullptr, cmd.data(), nullptr, nullptr, TRUE, 0, nullptr, root.string().c_str(), &si, &pi)) {
                CloseHandle(hReadPipe);

                std::string aesKeyLine = aesKey + "\n";
                DWORD written = 0;
                WriteFile(hWritePipe, aesKeyLine.data(), (DWORD)aesKeyLine.size(), &written, nullptr);
                CloseHandle(hWritePipe);

                SetStatus("Игра запущена!", 1.0f);
                ShowWindow(mainHwnd, SW_HIDE);
                WaitForSingleObject(pi.hProcess, INFINITE);
                CloseHandle(pi.hProcess);
                CloseHandle(pi.hThread);

                if (cfg.isPremium) {
                    fs::remove(corePak, ec);
                }

                ShowWindow(mainHwnd, SW_SHOW);
                SetStatus("Готов к запуску", 0.0f);
            } else {
                CloseHandle(hReadPipe);
                CloseHandle(hWritePipe);
                SetStatus("Ошибка запуска javaw.exe!", 0.0f);
            }
        } catch (const std::exception& e) {
            SetStatus(std::string("Ошибка: ") + e.what(), 0.0f);
        }
        busy.store(false);
    }
}