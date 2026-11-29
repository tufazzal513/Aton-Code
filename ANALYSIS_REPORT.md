# Aton-Code Repository Analysis (বাংলা)

**বিশ্লেষণের তারিখ:** 2026-11-29
**ব্রাঞ্চ:** `arena/062a4f20-aton-code` (বেস কমিট `a7620fb51b5d2735c7f8092389552cb9e41aba44` / `main`)
**রেপো পথ:** `/home/user/Aton-Code`
**মোট ফাইল (git বাদে):** 210টি (যেখানে কোটলিন সোর্সকোডের মোট লাইন সংখ্যা কোড-মডিউলগুলোর মাঝে chiqarিতруется; গিঠবヒスト্রি একটি একক কমিট: "Sync project files via Zip2Git")

---

## ১. প্রজেক্টের সংক্ষিপ্ত বিবরণ

| ক্ষেত্র | বিবরণ |
|-------|---------|
| **নাম** | ATON CODE (`metadata.json`, `rootProject.name`) |
| **বিবরণ** | নেটিভ Android AI কোডিং এজেন্ট যা ডেভেলপারদের ডিভাইসে সঠিকভাবে প্রজেক্ট তৈরি, ব্যবস্থাপনা, সম্পাদনা এবং বিল্ড করতে দেয় তাদের নিজস্ব AI প্রোভাইডার API কি ব্যবহার করে |
| **প্ল্যাটফর্ম** | Android (Kotlin + Jetpack Compose, Material 3) |
| **Min SDK** | 26 |
| **Target SDK** | 36 |
| **Java versão** | 11 |
| **বিল্ড সিস্টেম** | Gradle (Kotlin DSL) + version catalog (`gradle/libs.versions.toml`) |
| **অ্যাপ্লিকেশন আইডি** | `com.atoncode.app` |
| **নেমস্পেস** | `com.example` (build.gradle.kts-এ) |

এটি একটি **"on-device AI coding agent"** — ব্যবহারকারী কোনও প্রজেক্ট ফোল্ডার (Android SAF/tree URI üzerinden) খোলেন, একটি AI প্রোভাইডার (Gemini, OpenAI, Anthropic, Ollama ইত্যাদি) কনফিগার করেন, তারপর এজেন্টকে প্রজেক্টের ফাইল পড়া, সার্চ করা, সম্পাদনা করা, গিঠব অপারেশন এবং শেল কমান্ড চালানোর জন্য টাস্ক দেন।

---

## ২. রেপো কাঠামো (ফাইল ইনভেন্টরি)

```
Aton-Code/
├── .env.example                  # GEMINI_API_KEY প্লেসহোল্ডার (.env নেই - বিল্ড করার আগে তৈরি করতে হবে)
├── .gitignore
├── build.gradle.kts              # রুট বিল্ড ফাইল (প্লাগিন অ্যালিয়াস)
├── settings.gradle.kts           # └── include(":app"), রেজলভেশন রেপো
├── gradle.properties             # JVM আর্গ, ক্যাশিং, কনফিগারেশন-ক্যাশ
├── gradle/libs.versions.toml     # ডিপেন্ডেন্সি versió ক্যাটালগ
├── metadata.json                 # অ্যাপ মেটাডেটা (নাম, বিবরণ, জেমিনি সার্ভার-ಸাইড সক্ষমতা)
├── app/
│   ├── build.gradle.kts          # Compose, Room, WorkManager, OkHttp, kotlinx serialization, KSP, secrets প্লাগিন
│   ├── proguard-rules.pro
│   ├── src/
│   │   ├── main/
│   │   │   ├── AndroidManifest.xml (OINTERNET, POST_NOTIFICATIONS, FOREGROUND_SERVICE(dataSync),atoncode://github/oauth/callback)
│   │   │   ├── java/com/atoncode/app/
│   │   │   │   ├── AtonCodeApplication.kt + AppContainer (ডিপেন্ডেনশি কন্টেইনার)
│   │   │   │   ├── MainActivity.kt + AtonNavHost.kt + Routes.kt (নাভিগেশন)
│   │   │   │   ├── core/ai/                # AI প্রোভাইডার অ্যাডাপ্টער लेër
│   │   │   │   ├── core/agent/             # এজেন্ট লুপ, টুল রেজিস্ট্রি, এক্সিকিউটর, পারমিশন, প্রম্পট, ডিফ
│   │   │   │   ├── core/background/        # ব্যাকগ্রাউন্ড সার্ভিস, ওয়ার্কম্যান 돌아와
│   │   │   │   ├── core/commands/          # কাস্টম কমান্ড রেজলভার/এক্সিকিউটর
│   │   │   │   ├── core/database/          # Room এনটিটি + DAOs + ডাটাবেস
│   │   │   │   ├── core/files/             # ProjectFileManager (SAF), PathSanitizer, StorageBackend
│   │   │   │   ├── core/github/            # গিঠব API ক্লায়েন্ট, অথ, রেপো/ব্রাঞ্চ/কমিট/PR/ইস্যু/রিলিজ/গিস্ট/অ্যাকশনস
│   │   │   │   ├── core/mcp/               # মডেল কনটেক্সট প্রোটোকল ক্লায়েন্ট/সার্ভার ম্যানেজার
│   │   │   │   ├── core/network/           # রিমোট এন্ডপয়েন্ট ভ্যালিডেটর
│   │   │   │   ├── core/search/            # ওয়েব সার্চ রিপোজিটরি
│   │   │   │   ├── core/security/          # SecureKeyStore (এনক্রিপ্টেড কি স্টোরেজ)
│   │   │   │   ├── core/skills/            # এজেন্ট স্কিল লোডার/রেজিস্ট্রি/ভ্যালিডেটর
│   │   │   │   ├── core/terminal/          # অ্যান্ড্রয়েড শেল ব্যাকএন্ড, কಮ্যান্ড রিস্ক লেভেল
│   │   │   │   ├── data/                   # রিপোজিটরি (AtonRepository, ChatRepository), প্রেফারেন্স
│   │   │   │   ├── domain/model/           # ডোমেইন এনাম/ডেটা ক্লাস (এজেন্ট মোড, পারমিশন, কমাণ্ড রিস্ক ইত্যাদি)
│   │   │   │   ├── feature/                # UI ফিচার (চ্যাট, এডিটর, প্রোজেক্ট, প্রোভাইডার, সেশন, সেটিংস, টার্মিনাল, গিঠব)
│   │   │   │   ├── navigation/             # কম্পোজ নাভিগেশন হোস্ট
│   │   │   │   └── core/ui/theme/          # থিম, রঙ, টাইপোগ্রাফি
│   │   │   └── res/                      # কালার, স্ট্রিং, থিম, ফন্ট, মিপম্যাপ, ড্রਾਬল
│   │   └── androidTest/...
│   └── .gitignore
```

---

## ৩. আর্কিটেকচার ও ডিজাইন প্যাটার্ন

1. **AppContainer (প barok DI-সংকুলা):** `AtonCodeApplication.onCreate()`-এ একটি সিঙ্গেলটন কন্টেইনার যা ডাটাবেস, সিকিউর কি স্টোর, ফাইল ম্যানেজার, প্রেফারেন্স রিপোজিটরি, স্ট্রিমিং HTTP ক্লায়েন্ট, প্রোভাইডার রেজিস্ট্রি, এপি কি সিলেকশন ম্যানেজার, ব্যাকগ্রাউন্ড প্ল্যাটফর্ম ব্রিজ এবং মAIN `AtonRepository` তৈরি করে।
2. **Repository Pattern:** `AtonRepository` সমস্ত ডোমেইন (সেশন, মেসেজ, প্রজেক্ট, প্রোভাইডার, এপি কি, মডেল, এজেন্ট টাস্ক, টুল এক্সিকিউশন, ফাইল চেঞ্জ, পারমিশন রুল, গিঠব, টার্মিনাল ইত্যাদি) আপডেট কর আর쿼 কর।
3. **Room Database:** ২১টি এনটিটি (`sessions`, `messages`, `projects`, `providers`, `api_key_metadata`, `models`, `provider_connections`, `agent_tasks`, `tool_executions`, `file_changes`, `permission_rules`, `mcp_servers`, `custom_commands`, `skills`, `background_tasks`, `terminal_history`, `github_accounts`, `github_repositories`, `github_branches`, `github_operation_history`, `github_permissions`)।
4. **Agent Loop:** `AgentLoopController.runTask()` — একটি সীমাবদ্ধ (maxIterations/maxToolCalls), ক্যানসেলেবল, ডুপ্লিকেট-গার্ডেড লুপ যা AI মডেলের সাথে স্ট্রিম চ্যাট করে, টুল কল পার্স করে (নেটিভ টুল কলিং অথবা স্ট্রাকচারড JSON ফলব্যাক), টুল এক্সিকিউট করে, এবং ফাইনাল রেসপন্স ডাটাবেসে সংরক্ষণ করে।
5. **Tool System:** `AgentTool` ইন্টারফেস (নাম, বর্ণনা, অপারেশন কাইন্ড, প্যারামিটার স্কিমা, ভ্যালিডেশন, টার্গেট পাথ এক্সট্রাকশন, ডিফ প্রিভিউ, এক্সিকিউশন)। টুল রেজিস্ট্রিতে ২১টি বিল্ট-ইন টুল রয়েছে (ইনস্পেকশন/রিড/অ্যানালিসিস ১৪টি + মিউটেশন ৭টি), प्लাস অপশনাল টার্মিনাল টুল (Phase 6), গিঠব টুল, MCP টুল, কাস্টম কমান্ড এবং স্কিল-চালিত ডাইনামিক টুল।
6. **Permission System:** `AgentPermissionManager` — প্রমিশন মোড (Ask Every Time / Allow Read Only / Allow File Editing / Full Project Access), প্রমিশন ক্যাটাগরি, প্রজেক্ট-স্কোপড এবং গ্লোবাল রুল, সেনসিটিভ পাথ সুরক্ষা, 벌ক অপারেশন নোটিস, গিঠব-নির্দিষ্ট পারমিশন ম্যানেজার।
7. **UI:** Jetpack Compose + Material 3, বটম ন্যাভিগেশন бар (Sessions, Projects, Settings), ট্যাবলেটের জন্য নেভিগেশন রেইল, serta নেস্টেড নাভিগেশন গ্রাফ (SessionDetail, ProjectBrowser, Providers, GitHub Control Center, Terminal, Settings ইত্যাদি)।

---

## ৪. মূল মডিউল বিস্তারিত

### 4.1 AI প্রোভাইডার লেয়ার (`core/ai/`)
- **ProviderCatalog:** ১৪টি বিল্ট-ইন প্রোভাইডার প্রিসেট (OpenAI, Anthropic, Google Gemini, OpenRouter, Groq, DeepSeek, Mistral, xAI, Together, Cerebras, Fireworks, Perplexity, Hugging Face, Ollama, LM Studio) + ২টি কাস্টম প্রিসেট (OpenAI-Compatible, Anthropic-Compatible)। প্রতিটি প্রিসেটে প্রোটোকল, বেস URL, স্ট্রিমিং, টুল কলিং, মডেল ডিসকভারি, локал/কাস্টম ফ্ল্যাগ রয়েছে।
- **Adapter.Registry:** `ProviderAdapterRegistry` প্রোভায়্ডারকে সঠিক অ্যাডাপ্টערকে Map করে।
- **অ্যাডাপ্টערসমূহ:** `GeminiAdapter`, `AnthropicAdapter`, `OpenAiCompatibleAdapter`, `OllamaAdapter`। প্রতিটি কানেকশন টেস্ট, মডেল ডিসকভারি, SSE স্ট্রিমিং চ্যাট, টুল কল পার্সিং সাপোর্ট করে।
- **StreamingHttpClient:** OkHttp-ভিত্তিক স্ট্রিমিং HTTP ক্লায়েন্ট (প্রোভাইডার API কলের জন্য)।
- **ProviderValidator / ProviderErrorClassifier:** এন্ডপয়েন্ট ভ্যালিডেশন এবং HTTP এরর ক্লাসিফিকেশন (রেট লিমিট, কোটা, নেটওয়ার্ক, ইনভ্যালিড কি ইত্যাদি)।
- **ApiKeySelectionManager:** একাধিক এপি কির মাঝে iniciou selection, সাফল্য/ব্যর্থতার পর মেটাডেটা আপডেট, ফলব্যাক কি সিলেকশন (রেট লিমিটের পর অটোমেটিক কি স্বिच)।

### 4.2 এজেন্ট লুপ ও টুল সিস্টেম (`core/agent/`)
- **AgentLoopController:** একটি বাউন্ডেড এজেন্ট লুপ। পর্যায়সমূহ: THINKING → INSPECTING/APPLYING_CHANGES → STREAMING_RESPONSE → COMPLETED/FAILED/CANCELLED। নেটিভ টুল কলিং সমর্থন করলে সেটি ব্যবহার করে, না হলে `StructuredToolCallParser` மூலം মডেলের টেক্সট থেকে JSON টুল এনভেলপ পার্স করে। ডুপ্লিকেট টুল কল লूप ব্লক করা হয় (লগ daarvan)। এজেন্ট মোড অনুযায়ী টুল সেট ফিল্টার করা হয় (PLAN মোডে শুধুমাত্র রিড-অনলি টুল, BUILD মোডে সব টুল)।
- **AgentToolRegistry:** ২১টি বিল্ট-ইন টুল রেজিস্টার করে। মোড অনুযায়ী ফিল্টার (`toolsForMode`) এবং ডাইনামিক টুল যোগ করার সুযোগ (`withDynamicTools`)।
- **AgentToolExecutor:** প্রতিটি টুল কলের জন্য:
  ১. রেজিস্ট্রি লুকআপ + JSON আর্গুমেন্ট ভ্যালিডেশন
  ২. পাথ সেফটি ও প্ল্যান-মোড এনফোর্সমেন্ট
  ৩. পারমিশন ম্যানেজার সমீক্ষা (ALLOW / REQUIRE_APPROVAL / DENY)
  ৪. ইন্টারেক্টিভ আপ்ரোভাল ডায়ালগ (`PendingApprovalRequest` + ডিফ প্রিভিউ)
  ৫. টাইমআউটসহ এক্সিকিউশন (`withTimeout`), Room-এ `ToolExecutionEntity` + `FileChangeEntity` পরসistent করা
  ৬. সিক্রেট রdaction (`sanitizeTextForLog` — sk-, AIza, ghp, github_pat, Bearer প্যাটার্ন Redacted করে)
- **টুল ক্যাটাগরੀਆਂ:**
  - রিড/সার্চ/অ্যানালিসিস (14): `list_project_files`, `list_directory`, `get_project_structure`, `get_project_info`, `search_project_files`, `find_text_in_files`, `get_file_metadata`, `read_file`, `read_file_range`, `read_multiple_files`, `analyze_file`, `inspect_imports`, `find_references`, `detect_possible_errors`
  - মিউটেশন (7): `create_file`, `create_directory`, `write_file`, `replace_text`, `insert_text`, `delete_file`, `rename_file`
  - টার্মিনাল (7, অপশনাল Phase 6): `terminal_get_environment`, `terminal_get_working_directory`, `terminal_list_directory`, `terminal_run_command`, `terminal_get_process_status`, `terminal_get_command_output`, `terminal_stop_process`
- **DiffEngine:** ইউনিফাইড ডিফ জেনারেটর (CREATE/EDIT/DELETE/RENAME), SHA-256 ভেরিফিকেশন (রাইট পোস্ট-ভেরিফাই), লাইন-কাউంటিং।
- **CodeAnalysisHelper:** ফাইল অ্যানালিসিস (প্যাকেজ, ইমপোর্ট, ক্লাস/ফাংশন, TODO/FIXME), ইমপোর্ট এক্সট্রাকশন, স্ট্যাটিক এরর ডিটেকশন (ডেলিমিটার ব্যালেন্স, অক্লোজড কোট/কমেন্ট, JSON সিনট্যাক্স)।

### 4.3 পারমিশন ও নিরাপদ এক্সিকিউশন (`core/agent/AgentPermissionManager.kt`)
- `PermissionMode`: `ASK_EVERY_TIME`, `ALLOW_READ_ONLY`, `ALLOW_FILE_EDITING`, `FULL_PROJECT_ACCESS`
- `PermissionCategory`: ১৪টি ক্যাটাগরি (READ_FILES, EDIT_FILES, GITHUB_READ, GITHUB_WRITE, GITHUB_ADMIN, MCP_TOOLS, EXECUTE_COMMANDS ইত্যাদি)
- `PermissionDecision`: `ALLOW_ONCE`, `ALWAYS_ALLOW`, `DENY`
- সেনসিটিভ পাথ সুরক্ষা: `.env*`, `.git`, `local.properties`, `google-services.json`, `secrets.properties`, `service-account.json`, `id_rsa`, `id_ed25519`, `.keystore/.jks/.p12/.pem/.key/.secret` এক্সটেনশন — মিউটেশনের জন্য সর্বদা স্পষ্ট আপ்ரোভাল প্রয়োজন।
- 벌ক মিউটেশন (একটি টাস্কে ৩+ ফাইল পরিবর্তন) আপ்ரোভাল ট্রিগার করে যদি `FULL_PROJECT_ACCESS` সিলেক্ট করা না থাকে।
- PLAN মোডে সব মিউটেশন ব্লক করা হয় (শুধুমাত্র রিড-অনলি)। `ALLOW_READ_ONLY` মোডে সকолу মিউটেশন ব্লক করা হয়।

### 4.4 ডাটাবেস (`core/database/`)
Room এনটিটি (`Entities.kt`):
- `sessions`, `messages` — চ্যাট সেশন ও মেসেজ (টোকেন ব্যবহার, এরর টাইপসহ)
- `projects` — ওপেন প্রজেক্ট (tree URI, ডিসপ্লে পাথ, ডিটেক্টেড ফ্রেমওয়ার্ক মার্কার)
- `providers`, `api_key_metadata`, `models`, `provider_connections` — AI প্রোভাইডার কনফিগারেশন, এপি কি মেটাডেটা (মাস্কড প্রিভিউ, ফেলூர் কাউন্ট, কুলডাউন), মডেল ক্যাটালগ, কানেকশন স্ট্যাটাস
- `agent_tasks`, `tool_executions`, `file_changes` — এজেন্ট টাস্ক ন Tregে, টুল এক্সিকিউশন হিস্ট্রি, ফাইল পরিবর্তন লগ (অনডু সাপোর্টের জন্য `isUndone` ফ্ল্যাগ)
- `permission_rules` — প্রমিশন রুল (স্কোপ: GLOBAL বা প্রজেক্ট-ID)
- `mcp_servers`, `custom_commands`, `skills` — MCP সার্ভার, কাস্টম কমান্ড, এজেন্ট স্কিল
- `background_tasks`, `terminal_history` — ব্যাকগ্রাউন্ড টাস্ক স্ট্যাটাস, টার্মিনাল কমান্ড হিস্ট্রি (রিস্ক লেভেল, ক্যাটাগরি, আপ்ரোভাল সিদ্ধান্ত)
- `github_accounts`, `github_repositories`, `github_branches`, `github_operation_history`, `github_permissions` — গিঠব অ্যাকাউন্ট (OAuth PKCE/PAT/GitHub App), রেপো, ব্রাঞ্চ, অপারেশন হিস্ট্রি, গিঠব পারমিশন রুল

### 4.5 গিঠব ইন্টিগ্রেশন (`core/github/`)
- `GitHubApiClient` —.okHttp-ভিত্তিক রেস্ট API ক্লায়েন্ট
- `GitHubAuthManager` — OAuth PKCE ডিভাইস ফ্লো (`atoncode://github/oauth/callback` Intent ফিল্টারের মাধ্যমে) এবং PAT/GitHub App অথ
- ম্যানেজারসমূহ: `GitHubRepositoryManager`, `GitHubBranchManager`, `GitHubCommitManager`, `GitHubFileManager`, `GitHubPullRequestManager`, `GitHubIssuesManager`, `GitHubReleaseManager`, `GitHubGistManager`, `GitHubActionsManager`
- `GitHubPermissionManager` — রেপো-স্কোপড গিঠব পারমিশন (ASK_EVERY_TIME / ALWAYS_ALLOW / DENY)
- `GitHubToolRegistry` / `GitHubAgentTools` — গিঠব টুল যা এজেন্ট লুপে ইন্টিগ্রেটেড (গITHUB_READ/WRITE/Admin অপারেশন কাইন্ড)
- অডিট লগ: `github_operation_history` টেবিলে সব গিঠব অপারেশন লগ করা হয় (রিস্ক লেভেল, আপ্রোভাল স্ট্যাটাস, এক্সিকিউশন স্ট্যাটাস)।

### 4.6 অন্যান্য মডিউল
- **MCP (`core/mcp/`):** `McpClient`, `McpConnectionManager`, `McpProtocolHandler`, `McpServerManager`, `McpToolRegistry`, `McpTransport`, `McpResourceManager` — মডেল কনটেক্সট প্রোটোকল সার্ভার কানেকশন, টুল রিসোর্স ডিসকভারি, এক্সিকিউশন।
- **Search (`core/search/`):** `WebSearchClient`, `WebSearchRepository`, `WebSearchProviderRegistry` — ওয়েব সার্চ সাপোর্ট।
- **Security (`core/security/SecureKeyStore.kt`):** এনক্রিপ্টেড এপি কি স্টোরেজ (EncryptedSharedPreferences/Based Pattern)।
- **Skills (`core/skills/`):** `SkillLoader`, `SkillParser`, `SkillValidator`, `SkillRegistry`, `SkillRepository` — এজেন্ট স্কিল (সিস্টেম প্রম্পট অগমেন্টেশন) লোড ও ভ্যালিডেশন।
- **Commands (`core/commands/`):** কাস্টম কমান্ড রেজলভার ও এক্সিকিউটর (`{{input}}` প্লেসহোল্ডার সাপোর্টসহ)।
- **Terminal (`core/terminal/`):** `TerminalEngine`, `TerminalSession`, `TerminalCommand`, `TerminalProcessManager`, `TerminalPermissionManager`, `TerminalHistoryRepository` — অ্যান্ড্রয়েড শেল অ্যাক্সেস, কমান্ড রিস্ক লেভেল (SAFE → BLOCKED), ক্যাটাগরি (READ_ONLY, GIT, BUILD, NETWORK, DESTRUCTIVE ইত্যাদি), আপრ჊ móvil।
- **Background (`core/background/`):** `AgentBackgroundService` (Foreground Service, `dataSync` টাইপ), `AgentWorkManagerWorker`, `BackgroundExecutionCoordinator` — ব্যাকগ্রাউন্ডে এজেন্ট টাস্ক চালান এবং প্রসেস টারমিনেশনের পর interrupted রান রিকনসাইল করা (`reconcileInterruptedOnStartup`)।

---

## ৫. নিরapeutic বৈশিষ্ট্য (Security)

| বৈশিষ্ট্য | বাস্তবায়ন |
|---------|-------------|
| পথトラவர্সাল ব্লক | `PathSanitizer.sanitizeRelativePath()` — `..`, শুরুর `/`, নাল বাইট প্রত্যাখ্যান করে |
| সেনসিটিভ ফাইল সুরক্ষা | `.env`, `.git`, `keystore`, `id_rsa` ইত্যাদি মিউটেশন/রিডের জন্য আপ்ரোভাল প্রয়োজন |
| সিক্রেট রdaction | `AgentToolExecutor.sanitizeTextForLog()` — API কি/টোকেন `[REDACTED]` করলগে লিখে |
| এপি কি এনক্রিপশন | `SecureKeyStore` + `api_key_metadata` টেবিলে মাস্কড প্রিভিউ |
| গিঠব OAuth | PKCE ডিভাইস ফ্লো, কাস্টম 스キーム `atoncode://` কালব্যাক |
| নিরাপদ এন্ডপয়েন্ট | `RemoteEndpointValidator`/`ProviderValidator.validateEndpoint()` (ইনসিকিউর HTTP ব্লক করার অপশন) |
| কমান্ড রিস্ক লেভেল | টার্মিনাল কমান্ডকে SAFE..BLOCKED স tinhamে শ্রেণীবদ্ধ; HIGH_RISK/DESTRUCTIVE জন্য আপ்ரোভাল প্রয়োজন |

---

## ৬. বিল্ড কনফিগারেশন ও লক্ষ্য বিষয়

- `build.gradle.kts` (অ্যাপ): Compose BOM, Activity Compose, Material3, Room KTX + KSP, WorkManager, kotlinx.coroutines, kotlinx.serialization.json, OkHttp + logging-interceptor, androidx Datastore/DocumentFile, Navigation Compose, Compose UI testing, Robolectric।
- প্লাগিন: Android Application, Kotlin Compose, Kotlin Serialization, KSP, Google Secrets, Google Services।
- `secrets { propertiesFileName = ".env", defaultPropertiesFileName = ".env.example" }` — বিল্ডের সময় `.env` ফাইল প্রয়োজন (`GEMINI_API_KEY=your_api_key_here`)। বর্তমানে শুধুমাত্র `.env.example` আছে, `.env` নেই।
- `android.namespace = "com.example"` কিন্তু `applicationId = "com.atoncode.app"` — নেমস্পেস মিসম্যাচ (অ্যান্ড্রয়েড স্টুডিও সতর্কতা দিতে পারে, কিন্তু বিল্ড চলবে)।
- `minSdk 26`, `targetSdk 36`, `compileSdk 36` (Android 15 / VanillaIceCream)।

---

## ৭. টেকনিক্যাল দেনা / দৃষ্টি erforderlich বিষয় (Observations)

1. **`.env` ফাইল অনুপস্থিত:** শুধু `.env.example` রয়েছে। বিল্ড/রান করার আগে `.env` তৈরি করতে হবে (`GEMINI_API_KEY=<real_key>`)।
2. **নেমস্পেস মিসম্যাচ:** `namespace = "com.example"` বনাম `applicationId = "com.atoncode.app"` —운데ить 천 produziert। ক্লিন করার জন্য একটিকে অন্যটির সাথে মিলিয়ে নেওয়া উচিত।
3. ** হার্ডকোডেড ডিবাগ কীস্টোর পাসওয়ার্ড:** `storePassword = "android"`, `keyPassword = "android"` — শুধুমাত্র ডিবাগ বিল্ডের জন্য উপযুক্ত, রিলিজের জন্য এনভায়রনমেন্ট ভ্যারিয়েবল (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) প্রয়োজন।
4. **অ András-functional রেফারেন্স:** কোডে কিছু ক্লাস রেফারেন্স করা হয়েছে যা প্রথম দর্শনে মেইন ডিরেক্টরিতে তালিকাবদ্ধ নয় (যেমন `AndroidBackgroundPlatformBridge`, `McpAgentTool`) — এগুলো হয়তো অন্য ফাইলে ডিফাইনড বা কোড জেনারেটেড (KSP/Secrets প্লাগিনের ಮೂಲಕ)। কম্পাইলের আগে যাচাই করা উচিত।
5. **টেস্ট কভারেজ সীমিত:** শুধু একটি ইনস্ট্রুমেন্টেড টেস্ট (`ExampleInstrumentedTest.kt`) রয়েছে; ইউনিট টেস্টের ডিপেন্ডেন্সি (JUnit, Robolectric, Coroutines Test) আছে কিন্তু বাস্তব টেস্ট কম।
6. **`
firebase` এবং `camera`, `retrofit`, `moshi`, `coil`, `accompanist` ডিপেন্ডেন্সি কমেন্ট আউট করা আছে (ভবিষ্যৎ এক্সটেনশনের জন্য)।
7. **মMainActivity.IntentFilter:** `atoncode://github/oauth/callback` — গিঠব OAuth রিডাইরেক্ট handlers আছে; `onNewIntent`-ও হ্যান্ডল করা হয়েছে।
8. **অ্যানালিটিকস/ক্র্যাশ রিপোর্টিং নেই:** ফায়ারবেস/ক্র্যাশলাইটিক্স ডিপেন্ডেন্সি কমেন্ট আউট করা।

---

## ৮. উপসংহার

**Aton-Code** একটি পূর্ণাঙ্গ, প্রোডাকশন-মinden Android AI কোডিং এজেন্ট অ্যাপ। এর শক্তির দিক:
- ১৪+ AI প্রোভাইডার সাপোর্ট (ক্লাউড + locales Ollama/LM Studio)
- বাউন্ডেড, আপ்ரোভাল-গেটেড এজেন্ট লুপে ২১+ বিল্ট-ইন টুল
- granular পারমিশন ও সেনসিটিভ পাথ সুরক্ষা
- গিঠব পূর্ণ ইন্টিগ্রেশন (OAuth, রেপো, ব্রাঞ্চ, PR, ইস্যু, রিলিজ, গিস্ট, অ্যাকশনস, অডিট লগ)
- Room-ভিত্তি পারসিস্টেন্ট লেয়ার (সেশন, মেসেজ, টাস্ক, টুল এক্সিকিউশন, ফাইল চেঞ্জ, গিঠব হিস্ট্রি)
- ব্যাকগ্রাউন্ড এক্সিকিউশন (Foreground Service + WorkManager) ও রিকনসাইলেশন
- টার্মিনাল অ্যাক্সেস (শেল, কমান্ড রিস্ক লেভেল, হিস্ট্রি)
- আধুনিক Compose + Material 3 UI (চ্যাট, কোড এডিটর, সিনট্যাক্স হাইলাইটিং, গিঠব কন্ট্রোল সেন্টার)

বিল্ড করার জন্য প্রয়োজন: `.env` ফাইল তৈরি (GEMINI_API_KEY), Android Studio Arctic Fox+ (কম্পোজ সাপোর্টসহ), এবং একটি valid Android SDK (API 36)।

ফাইলটি workspace-এ লিখে preserved করা হলো: `ANALYSIS_REPORT.md`।

---

*বিশ্লেষণ শেষ। এরপর কোনো নির্দিষ্ট মডিউলে গভীরে যেতে চাইলে বা কোনো ফিচার যোগ করতে চাইলে জানান।*