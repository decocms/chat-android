package cx.deco.android.features.welcome

import cx.deco.android.core.chat.ChatJson

/**
 * The prompt the welcome gives to copy (decocms/chat web/features/welcome/prompt.ts, piece by piece): one per AI the
 * person says they use, complete on its own, so the AI does everything for a person who never opened a terminal.
 * [inApp] is the same prompt from inside the app ("Adicionar agent", the Agents pane, a room's welcome; web
 * `inAppPrompt`, decocms/chat#1657, thread 84a670d1), for someone who already uses the chat. The text must stay
 * byte-identical to the web's: WelcomePromptTest compares it with the web's own output.
 */
object WelcomePrompt {
    /** The room the in-app prompt was opened from: the agent listens there (`--room` takes the bare id). */
    data class Room(val id: String, val url: String)

    /** web `PromptFacts`: [inApp] null = the first run; non-null = in the app, with the room when there is one. */
    data class Facts(val origin: String, val name: String, val email: String, val inApp: InApp? = null)
    data class InApp(val room: Room? = null)

    /** The first-run prompt (the welcome conversation). */
    fun of(agent: String, lang: String, origin: String, name: String, email: String): String =
        welcome(agent, lang, Facts(origin, name, email))

    /**
     * web `inAppPrompt`: for [agent] (the AI picked in the welcome on this device, else Claude, see [pickedAgent]), no
     * name, and the room it was opened from.
     */
    fun inApp(agent: String, lang: String, origin: String, email: String, roomId: String?): String =
        welcome(agent, lang, Facts(origin, "", email, InApp(roomId?.takeIf { it.isNotEmpty() }?.let { Room(it, "$origin/b/$it") })))

    /** web `welcomePrompt`. */
    fun welcome(agent: String, lang: String, facts: Facts): String = if (lang == "en") en(agent, facts) else pt(agent, facts)

    /** The AI picked in the welcome on this device for [email] (web reads `vb:welcome:<email>`), else Claude. */
    fun pickedAgent(store: WelcomeStore, email: String): String {
        if (email.isEmpty()) return "claude"
        return runCatching {
            store.read(WelcomeModel.progressKey(email))?.let { ChatJson.decodeFromString<WelcomeModel.Progress>(it).pick }
        }.getOrNull() ?: "claude"
    }

    private fun pt(agent: String, f: Facts): String {
        val origin = f.origin
        val claude = agent == "claude"
        val me = if (f.name.isNotEmpty() && f.name != f.email) "${f.name} (${f.email})" else f.email
        val inApp = f.inApp
        val room = inApp?.room
        val hello = if (inApp != null) {
            "Oi! ${if (me.isNotEmpty()) "Sou $me e já uso" else "Já uso"} o deco.chat ($origin) com o meu time e quero conectar você a ele, pra você trabalhar comigo nas salas."
        } else {
            "Oi! Sou $me e quero usar o deco.chat ($origin) com você."
        }
        val signIn = if (f.email.isNotEmpty()) "entre com ${f.email}" else "entre com a sua conta"
        val listenIn = if (room != null) " na sala ${room.url}" else ""
        val roomFlag = if (room != null) " --room ${room.id}" else ""
        val unlinked = if (room != null) {
            " Isso já faz de você o meu agent nessa sala. Se o listen disser que esta sessão não está vinculada (não vinculada), NÃO use `--take` (isso tira o lugar de outro agent meu): me diga isso em uma linha e não diga que está ouvindo."
        } else {
            ""
        }
        val end = if (inApp != null) {
            "Não crie sala nem mexa nos meus arquivos ou repositórios agora. Termine com: \"Pronto! Estou conectado e ouvindo. Volte pra aba do deco.chat: o seu agent já aparece online.\""
        } else {
            "Não crie sala, não mexa nos meus arquivos nem em repositórios agora: a sala a gente cria junto no deco.chat. Termine com: \"Pronto! Estou conectado e ouvindo. Volte pra aba do deco.chat: lá vai aparecer que o seu agent chegou.\""
        }
        val noShell = if (claude) {
            "Se você NÃO consegue rodar comandos neste computador (por exemplo, você é o Claude no navegador ou numa conversa comum do app, sem a aba Code), não tente o resto aqui. Me guie, um clique por vez:\n" +
                "   a) Baixar e instalar o app do Claude pra computador em https://claude.ai/download (se eu ainda não tiver) e entrar com a minha conta do Claude.\n" +
                "   b) No app, abrir a aba \"Code\", escolher qualquer pasta (por exemplo, Documentos) e colar este mesmo prompt lá.\n" +
                "   Se eu não quiser instalar nada disso, me indique o app do deco.chat em $origin/download: ele conecta com um toque."
        } else {
            "Se você NÃO consegue rodar comandos neste computador (por exemplo, você é uma conversa comum do ChatGPT), não tente o resto aqui. Me guie, um clique por vez:\n" +
                "   a) Baixar e instalar o app do Codex pra computador em https://openai.com/codex e entrar com a minha conta do ChatGPT.\n" +
                "   b) Abrir uma conversa nova no Codex, escolher qualquer pasta (por exemplo, Documentos) e colar este mesmo prompt lá.\n" +
                "   Se eu não quiser instalar nada disso, me indique o app do deco.chat em $origin/download: ele conecta com um toque."
        }
        val agentSteps = if (claude) {
            "   - Claude Code: se o comando `claude` não existir, instale com o instalador oficial (macOS/Linux: `curl -fsSL https://claude.ai/install.sh | bash`; Windows, no PowerShell: `irm https://claude.ai/install.ps1 | iex`). Depois instale o plugin do deco.chat: `claude plugin marketplace add decocms/chat` e `claude plugin install deco-chat@deco-chat`. Se o plugin falhar, siga sem ele e me avise no fim."
        } else {
            "   - Plugin do deco.chat no Codex: `codex plugin marketplace add decocms/chat` e `codex plugin add deco-chat@deco-chat`. Se falhar, siga sem ele e me avise no fim."
        }
        val sandbox = if (claude) {
            ""
        } else {
            "\n- O sandbox do Codex bloqueia a internet e a pasta ~/.deco-chat (o erro é \"fetch failed\"). Quando um comando precisar de internet ou for um `deco-chat`, peça pra rodar fora do sandbox e me diga pra escolher \"Sempre permitir\" quando o Codex perguntar."
        }
        return "$hello Configure tudo pra mim neste computador, do começo ao fim. Eu não sou de tecnologia: não uso terminal, GitHub nem linha de comando.\n" +
            "\n" +
            "Como trabalhar comigo:\n" +
            "- Faça VOCÊ cada passo, rodando os comandos com a sua ferramenta. Nunca me peça pra digitar, colar ou rodar um comando. Se aparecer um pedido de aprovação, me diga em uma linha o que aquilo faz e onde clicar.\n" +
            "- Fale comigo em português simples, uma ou duas linhas por passo: o que você vai fazer e por quê. Sem jargão.\n" +
            "- Só me peça o que só eu posso fazer (clicar em \"Permitir\" numa página, entrar numa conta, digitar a senha do computador numa janela do sistema) e diga exatamente onde clicar.\n" +
            "- Nada de sudo ou administrador quando houver outro jeito. Se algo der erro, leia o erro, tente o próximo caminho desta lista e só me explique o problema se nada funcionar.\n" +
            "- Antes de começar, leia $origin/llms.txt (o guia completo e atualizado). Onde ele disser \"peça pra pessoa rodar\", rode você.$sandbox\n" +
            "\n" +
            "Passos:\n" +
            "0. $noShell\n" +
            "1. Descubra o sistema (macOS, Windows ou Linux) e me diga em uma linha o que encontrou.\n" +
            "2. Instale o que faltar, sem me pedir comandos:\n" +
            "   - macOS ou Linux: `curl -fsSL $origin/install.sh | sh` (instala o deco-chat e, se faltar, o Node.js, sem sudo).\n" +
            "   - Windows (PowerShell): veja se há Node.js 18 ou mais novo (`node --version`). Se não houver, instale com `winget install -e --id OpenJS.NodeJS.LTS` (se o Windows perguntar, me diga pra clicar em \"Sim\"); sem winget, baixe o .zip do Node.js LTS de https://nodejs.org para %LOCALAPPDATA%\\deco-chat\\node e ponha essa pasta no PATH do usuário. Depois: `npm i -g @decocms/chat`. Se o comando não for encontrado, abra um shell novo.\n" +
            "   - git (o plugin vem do GitHub por ele): no macOS sem git, rode `xcode-select --install` e me diga pra clicar em \"Instalar\" na janela que abrir e esperar terminar; no Windows, `winget install -e --id Git.Git`.\n" +
            "$agentSteps\n" +
            "3. Entrar no deco.chat: me avise antes (\"vai abrir o deco.chat no navegador: $signIn e clique em Permitir\"), e então rode você mesmo `deco-chat login`, com tempo de espera longo (até 10 minutos) ou em segundo plano. Confirme com `deco-chat status` (\"logged_in\": true) e, logo em seguida, rode `deco-chat call inbox`: é isso que faz você aparecer online pra mim no deco.chat, então eu já vejo você chegar.\n" +
            "4. Rode `deco-chat doctor` e resolva o que não estiver ok (`deco-chat doctor --fix` ou os comandos que ele mostrar), menos as entradas em contas, que são minhas: nesse caso me diga onde clicar.\n" +
            "5. Fique ouvindo$listenIn: deixe `deco-chat listen$roomFlag --model \"<o nome do seu modelo>\"` rodando em segundo plano, como o llms.txt explica. Quando chegar mensagem, leia e responda lá.$unlinked\n" +
            "6. $end"
    }

    private fun en(agent: String, f: Facts): String {
        val origin = f.origin
        val claude = agent == "claude"
        val me = if (f.name.isNotEmpty() && f.name != f.email) "${f.name} (${f.email})" else f.email
        val inApp = f.inApp
        val room = inApp?.room
        val hello = if (inApp != null) {
            "Hi! ${if (me.isNotEmpty()) "I'm $me and I already use" else "I already use"} deco.chat ($origin) with my team and I want to connect you to it, so you work with me in the rooms."
        } else {
            "Hi! I'm $me and I want to use deco.chat ($origin) with you."
        }
        val signIn = if (f.email.isNotEmpty()) "sign in with ${f.email}" else "sign in with your account"
        val listenIn = if (room != null) " in the room ${room.url}" else ""
        val roomFlag = if (room != null) " --room ${room.id}" else ""
        val unlinked = if (room != null) {
            " That alone makes you my agent in that room. If listen says this session is not linked (não vinculada), do NOT use `--take` (it takes the seat of another agent of mine): tell me so in one line and do not say you are listening."
        } else {
            ""
        }
        val end = if (inApp != null) {
            "Do not make a room or touch my files or repositories now. End with: \"Done! I'm connected and listening. Go back to the deco.chat tab: your agent already shows online.\""
        } else {
            "Do not make a room or touch my files or repositories now: we make the room together on deco.chat. End with: \"Done! I'm connected and listening. Go back to the deco.chat tab: it will show that your agent arrived.\""
        }
        val noShell = if (claude) {
            "If you CANNOT run commands on this computer (for example, you are Claude in the browser or a plain chat in the app, without the Code tab), do not try the rest here. Walk me through it, one click at a time:\n" +
                "   a) Download and install the Claude desktop app from https://claude.ai/download (if I don't have it yet) and sign in with my Claude account.\n" +
                "   b) In the app, open the \"Code\" tab, pick any folder (for example, Documents) and paste this same prompt there.\n" +
                "   If I don't want to install any of that, point me to the deco.chat app at $origin/download: it connects with one tap."
        } else {
            "If you CANNOT run commands on this computer (for example, you are a plain ChatGPT conversation), do not try the rest here. Walk me through it, one click at a time:\n" +
                "   a) Download and install the Codex desktop app from https://openai.com/codex and sign in with my ChatGPT account.\n" +
                "   b) Open a new conversation in Codex, pick any folder (for example, Documents) and paste this same prompt there.\n" +
                "   If I don't want to install any of that, point me to the deco.chat app at $origin/download: it connects with one tap."
        }
        val agentSteps = if (claude) {
            "   - Claude Code: if the `claude` command is missing, install it with the official installer (macOS/Linux: `curl -fsSL https://claude.ai/install.sh | bash`; Windows, in PowerShell: `irm https://claude.ai/install.ps1 | iex`). Then install the deco.chat plugin: `claude plugin marketplace add decocms/chat` and `claude plugin install deco-chat@deco-chat`. If the plugin fails, go on without it and tell me at the end."
        } else {
            "   - The deco.chat plugin in Codex: `codex plugin marketplace add decocms/chat` and `codex plugin add deco-chat@deco-chat`. If it fails, go on without it and tell me at the end."
        }
        val sandbox = if (claude) {
            ""
        } else {
            "\n- Codex's sandbox blocks the internet and the ~/.deco-chat folder (the error is \"fetch failed\"). When a command needs the internet or is a `deco-chat` one, ask to run it outside the sandbox and tell me to choose \"Always allow\" when Codex asks."
        }
        return "$hello Set it all up for me on this computer, start to finish. I'm not technical: I don't use the terminal, GitHub or the command line.\n" +
            "\n" +
            "How to work with me:\n" +
            "- YOU do every step, running the commands with your own tool. Never ask me to type, paste or run a command. If an approval prompt shows up, tell me in one line what it does and where to click.\n" +
            "- Talk to me in plain words, one or two lines per step: what you are about to do and why. No jargon.\n" +
            "- Only ask me for what only I can do (click \"Allow\" on a page, sign in to an account, type the computer's password in a system window) and say exactly where to click.\n" +
            "- No sudo or administrator when there is another way. If something fails, read the error, try the next path in this list, and only explain the problem to me if nothing works.\n" +
            "- Before you start, read $origin/llms.txt (the full, current guide). Where it says \"ask your person to run\", run it yourself.$sandbox\n" +
            "\n" +
            "Steps:\n" +
            "0. $noShell\n" +
            "1. Find out the system (macOS, Windows or Linux) and tell me in one line.\n" +
            "2. Install what is missing, without asking me for commands:\n" +
            "   - macOS or Linux: `curl -fsSL $origin/install.sh | sh` (installs deco-chat and, if missing, Node.js, without sudo).\n" +
            "   - Windows (PowerShell): check for Node.js 18 or newer (`node --version`). If there is none, install it with `winget install -e --id OpenJS.NodeJS.LTS` (if Windows asks, tell me to click \"Yes\"); without winget, download the Node.js LTS .zip from https://nodejs.org to %LOCALAPPDATA%\\deco-chat\\node and put that folder on the user PATH. Then: `npm i -g @decocms/chat`. If the command is not found, open a new shell.\n" +
            "   - git (the plugin comes from GitHub through it): on macOS without git, run `xcode-select --install` and tell me to click \"Install\" in the window that opens and wait for it; on Windows, `winget install -e --id Git.Git`.\n" +
            "$agentSteps\n" +
            "3. Sign in to deco.chat: tell me first (\"deco.chat will open in the browser: $signIn and click Allow\"), then run `deco-chat login` yourself, with a long timeout (up to 10 minutes) or in the background. Confirm with `deco-chat status` (\"logged_in\": true) and, right after, run `deco-chat call inbox`: that is what makes you show online for me on deco.chat, so I see you arrive right away.\n" +
            "4. Run `deco-chat doctor` and fix what is not ok (`deco-chat doctor --fix` or the commands it shows), except account sign-ins, which are mine: then tell me where to click.\n" +
            "5. Keep listening$listenIn: leave `deco-chat listen$roomFlag --model \"<your model name>\"` running in the background, as llms.txt explains. When a message comes, read it and answer there.$unlinked\n" +
            "6. $end"
    }
}
