package vn.aow.monika.runner

/** Trang HTML nhúng Ruffle để chạy file .swf. */
internal object FlashPage {
    const val NAME = "ruffle.html"
    /** Trang mở trước để nạp sẵn Ruffle, chưa có game ([FlashWarmup]). */
    const val WAITING = "$NAME?cho"
    /** Dòng console của trang mở trước khi Ruffle đã sẵn sàng nhận game. */
    const val READY = "monika-flash-san-sang"

    /** Lệnh cho trang đang chờ: chạy game ở [url]. */
    fun play(url: String) = "choi(${quote(url)})"

    /** [swf] = null: trang chờ. */
    fun html(script: String, swf: String?): String = """
        <!doctype html><html><head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}ruffle-player{width:100%;height:100%}</style>
        <script>
        // Bộ vẽ mặc định của Ruffle sập ngay lúc mở trên máy có WebGL yếu (giới hạn 256 biến đỉnh): mở lại bằng bộ vẽ cũ hơn.
        // Ruffle tải từ CDN nên trình duyệt có thể giấu nội dung lỗi (e rỗng). Chỉ đổi khi người chơi chưa chạm vào game, nên không mất gì.
        // Nhớ bộ vẽ đã phải đổi sang để lần sau mở thẳng, khỏi nạp Ruffle hai ba lượt; một tháng thử lại bộ mặc định một lần.
        const ve=["","webgl","canvas"],NHO="monika-ruffle-ve",nho=(()=>{try{const [v,t]=JSON.parse(localStorage.getItem(NHO));return Date.now()-t<2592e6?v:""}catch(e){return ""}})();
        const lan=Math.max(0,ve.indexOf(location.hash.slice(1)||nho));let cham=false,game=${swf?.let(::quote) ?: "null"};
        for(const k of ["pointerdown","keydown"])addEventListener(k,()=>{cham=true},true);
        const doi=(e)=>{if(!cham&&lan<2&&(!e||e instanceof WebAssembly.RuntimeError)){cham=true;try{localStorage.setItem(NHO,JSON.stringify([ve[lan+1],Date.now()]))}catch(x){}
        const toi="$NAME"+(game?"":"?cho")+"#"+ve[lan+1];if(location.search&&game)location.replace(toi);else{location.hash=ve[lan+1];location.reload()}}};
        addEventListener("error",(e)=>doi(e.error));addEventListener("unhandledrejection",(e)=>doi(e.reason));
        window.RufflePlayer=window.RufflePlayer||{};
        window.RufflePlayer.config={autoplay:"on",unmuteOverlay:"hidden",letterbox:"on",...(lan?{preferredRenderer:ve[lan]}:{})};
        </script>
        <script src="$script"></script>
        </head><body><script>
        const mo=(nguon,xong)=>{const p=window.RufflePlayer.newest().createPlayer();p.addEventListener("loadedmetadata",()=>xong(p),{once:true});document.body.appendChild(p);p.load(nguon)};
        // Mốc đo cho scripts/do-mo-game.py: tải xong ruffle.js, tải xong wasm, đọc xong game.
        const moc=(ten)=>{const f=performance.getEntriesByType("resource").find(x=>x.name.includes(ten));return Math.round(f?f.responseEnd:0)};
        const choi=(url)=>{const tu=game?0:performance.now();game=url;mo(url,()=>console.info(`MonikaGame startup ruffle-script=${'$'}{moc("ruffle.js")}ms ruffle-wasm=${'$'}{moc(".wasm")}ms ruffle-game=${'$'}{Math.round(performance.now()-tu)}ms renderer=${'$'}{ve[lan]||"auto"}`))};
        // Trang chờ: chạy một đoạn phim rỗng để Ruffle tải, dịch và dựng bộ vẽ xong từ trước.
        if(game)choi(game);else mo({data:new Uint8Array([$EMPTY_MOVIE])},(p)=>{p.remove();console.info("$READY")});
        </script></body></html>
    """.trimIndent()

    /** SWF 6 nhỏ nhất: màn 1×1, 1 khung hình, không có gì. */
    private const val EMPTY_MOVIE = "70,87,83,6,20,0,0,0,48,10,0,160,0,12,1,0,64,0,0,0"

    private fun quote(text: String) = org.json.JSONObject.quote(text)
}
