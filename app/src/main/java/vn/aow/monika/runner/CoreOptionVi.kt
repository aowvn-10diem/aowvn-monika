package vn.aow.monika.runner

import vn.aow.monika.config.CoreOptionText
import java.text.Normalizer

/**
 * Bảng dịch tên và giá trị tùy chọn của các lõi giả lập, tra theo *khoá* (không theo tên tiếng Anh, vì tên đổi
 * giữa các bản lõi còn khoá thì không).
 *
 * - CHỈ để hiển thị: giá trị gửi cho lõi và giá trị lưu lại vẫn là bản gốc.
 * - Config luôn thắng: `coreOptionText.labels` nhận tên gốc hoặc khoá; `coreOptionText.values` nhận giá trị gốc,
 *   hoặc "khoá=giá trị" khi cùng một giá trị mang nghĩa khác nhau ở hai tùy chọn.
 * - Khoá hay giá trị không có trong bảng → giữ nguyên chữ của lõi, không đoán nghĩa.
 *
 * Bản PC (pc/) dùng thẳng tệp này, nên ở đây không được gọi tới Android.
 *
 * Mỗi dòng của bảng: `khoá | tên tiếng Việt | giá trị=chữ hiện; giá trị=chữ hiện`. Dấu `#` trong khoá là một con số
 * (đưa vào tên ở chỗ `#`); giá trị `*` là mọi con số còn lại, vd. `*=*%` hiện 50 thành "50%".
 */
object CoreOptionVi {
    private class Entry(val label: String, val values: Map<String, String>)

    /** Từng dòng của bảng (test soi dòng viết sai). */
    internal val rows: List<String>
        get() = listOf(MGBA, PPSSPP, MELONDS, PCSX, GAMBATTE, SNES9X, FCEUMM, GENESIS).flatMap { it.trim().lines() }.map { it.trim() }

    private val table: Map<String, Entry> by lazy {
        rows.associate { row ->
            val part = row.split(" | ")
            val values = part.getOrNull(2).orEmpty().split("; ").filter { it.isNotEmpty() }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
            part[0] to Entry(part[1], values)
        }
    }

    private val number = Regex("""\d+(?!.*\d)""")
    private val digits = Regex("""-?\d+(\.\d+)?""")

    private fun entry(key: String): Entry? = table[key] ?: table[number.replace(key, "#")]

    /** Tên tiếng Việt của tùy chọn; null = chưa dịch. */
    fun label(key: String): String? {
        table[key]?.let { return it.label }
        val n = number.find(key)?.value ?: return null
        return table[number.replace(key, "#")]?.label?.replace("#", n.trimStart('0').ifEmpty { "0" })
    }

    /** Chữ hiển thị cho từng giá trị trong [values] của tùy chọn [key]; [common] = bản dịch chung từ config. */
    fun values(key: String, values: List<String>, text: CoreOptionText, common: Map<String, String> = text.values): Map<String, String> {
        val own = entry(key)?.values.orEmpty()
        val any = own["*"]
        val shown = HashMap(COMMON + common)
        for (v in values) {
            val t = text.values["$key=$v"] ?: own[v] ?: any?.takeIf { digits.matches(v) }?.replace("*", v)
            if (t != null) shown[v] = t
        }
        return shown
    }

    /** Xếp theo bảng chữ cái tiếng Việt (Đ sau D), số theo độ lớn ("thứ 2" trước "thứ 10"). */
    fun <T> sorted(options: List<T>, label: (T) -> String): List<T> = options.sortedWith(compareBy({ sortKey(label(it)) }, { label(it) }))

    /** Không dùng Collator của Java: bản PC dịch thẳng ra .exe không mang theo bảng chữ tiếng Việt của nó. Dấu thanh không tính khi xếp. */
    private fun sortKey(text: String): String {
        val bare = Normalizer.normalize(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(TONES, ""), Normalizer.Form.NFC)
        return DIGITS.replace(bare) { it.value.padStart(4, '0') }.map { c -> ALPHABET.indexOf(c).let { i -> if (i < 0) c else 'a' + i } }.joinToString("")
    }

    private const val ALPHABET = "aăâbcdđeêfghijklmnoôơpqrstuưvwxyz"
    private val TONES = Regex("[\u0300\u0301\u0303\u0309\u0323]")
    private val DIGITS = Regex("""\d+""")

    /** Giá trị hay gặp ở nhiều lõi mà config chưa có. */
    private val COMMON: Map<String, String> = buildMap {
        listOf("on", "ON", "yes").forEach { put(it, "Bật") }
        listOf("off", "OFF", "no").forEach { put(it, "Tắt") }
        put("default", "Mặc định")
        put("None", "Không")
        val colors = mapOf(
            "White" to "Trắng", "Black" to "Đen", "Red" to "Đỏ", "Green" to "Xanh lá", "Blue" to "Xanh dương",
            "Yellow" to "Vàng", "Orange" to "Cam", "Cyan" to "Lục lam", "Violet" to "Tím", "Purple" to "Tía",
            "Pink" to "Hồng", "25% Grey" to "Xám 25%", "50% Grey" to "Xám 50%", "75% Grey" to "Xám 75%",
        )
        colors.forEach { (en, vi) ->
            put(en, vi)
            put("$en (blend)", "$vi (hòa nền)")
        }
    }
}

/** GBA, Game Boy (mGBA). */
private val MGBA = """
    mgba_gb_model | Đời máy Game Boy (mở lại game) | Autodetect=Tự nhận
    mgba_use_bios | Dùng tệp BIOS nếu có (mở lại game)
    mgba_skip_bios | Bỏ đoạn mở đầu BIOS (mở lại game)
    mgba_gb_colors | Bảng màu Game Boy mặc định | Grayscale=Thang xám
    mgba_gb_colors_preset | Bảng màu Game Boy theo máy (mở lại game) | 0=Mặc định; 1=Chỉ Game Boy Color; 2=Chỉ Super Game Boy; 3=Tất cả
    mgba_sgb_borders | Viền Super Game Boy (mở lại game)
    mgba_color_correction | Chỉnh màu giống màn hình máy thật | GBA=Game Boy Advance; GBC=Game Boy Color
    mgba_interframe_blending | Hòa các khung hình liền nhau | mix=Đơn giản; mix_smart=Thông minh; lcd_ghosting=Bóng mờ LCD (kỹ); lcd_ghosting_fast=Bóng mờ LCD (nhanh)
    mgba_audio_low_pass_filter | Lọc âm thanh
    mgba_audio_low_pass_range | Mức lọc âm thanh | *=*%
    mgba_allow_opposing_directions | Cho bấm hai hướng ngược nhau | no=Tắt; yes=Bật
    mgba_solar_sensor_level | Mức nắng của cảm biến ánh sáng | sensor=Theo cảm biến máy
    mgba_force_gbp | Rung kiểu Game Boy Player (mở lại game)
    mgba_idle_optimization | Bỏ vòng lặp chờ (nhẹ máy) | Remove Known=Bỏ vòng đã biết; Detect and Remove=Tự tìm rồi bỏ; Don't Remove=Không bỏ
    mgba_frameskip | Bỏ khung hình (tăng tốc máy yếu) | auto_threshold=Tự động theo ngưỡng; fixed_interval=Đều đặn
    mgba_frameskip_threshold | Ngưỡng bỏ khung hình | *=*%
    mgba_frameskip_interval | Số khung hình bỏ mỗi lần
"""

/** PSP (PPSSPP). */
private val PPSSPP = """
    ppsspp_cpu_core | Cách chạy CPU | JIT=JIT (nhanh); IR JIT=Thông dịch IR; Interpreter=Thông dịch (chậm)
    ppsspp_fast_memory | Truy cập bộ nhớ nhanh
    ppsspp_ignore_bad_memory_access | Bỏ qua lỗi truy cập bộ nhớ
    ppsspp_io_timing_method | Cách tính giờ đọc đĩa | Fast=Nhanh; Host=Theo máy; Simulate UMD delays=Giả độ trễ đĩa UMD
    ppsspp_force_lag_sync | Ép khớp theo giờ thật (ít trễ)
    ppsspp_locked_cpu_speed | Khóa tốc độ CPU của PSP
    ppsspp_memstick_inserted | Gắn thẻ nhớ Memory Stick
    ppsspp_cache_iso | Nạp cả đĩa ISO vào RAM
    ppsspp_cheats | Hỗ trợ mã cheat của lõi
    ppsspp_cheats_refresh | Bao lâu áp lại mã cheat | *=* ms
    ppsspp_language | Ngôn ngữ báo cho game | Automatic=Tự động; English=Tiếng Anh; Japanese=Tiếng Nhật; French=Tiếng Pháp; Spanish=Tiếng Tây Ban Nha; German=Tiếng Đức; Italian=Tiếng Ý; Dutch=Tiếng Hà Lan; Portuguese=Tiếng Bồ Đào Nha; Russian=Tiếng Nga; Korean=Tiếng Hàn; Chinese Traditional=Tiếng Trung phồn thể; Chinese Simplified=Tiếng Trung giản thể
    ppsspp_psp_model | Đời máy PSP | psp_1000=PSP-1000; psp_2000_3000=PSP-2000/3000
    ppsspp_start_in_xmb | Mở vào màn hình chính XMB
    ppsspp_backend | Thư viện vẽ hình | opengl=OpenGL; vulkan=Vulkan; d3d11=D3D11
    ppsspp_software_rendering | Vẽ bằng phần mềm (chậm)
    ppsspp_internal_resolution | Độ phân giải vẽ (nét hơn, nặng hơn) | 480x272=1x; 960x544=2x; 1440x816=3x; 1920x1088=4x; 2400x1360=5x; 2880x1632=6x; 3360x1904=7x; 3840x2176=8x; 4320x2448=9x; 4800x2720=10x
    ppsspp_mulitsample_level | Khử răng cưa MSAA
    ppsspp_cropto16x9 | Cắt vừa tỉ lệ 16:9
    ppsspp_frameskip | Bỏ khung hình (tăng tốc máy yếu)
    ppsspp_frameskiptype | Cách tính khung hình bỏ | Number of frames=Theo số khung; Percent of FPS=Theo phần trăm FPS
    ppsspp_auto_frameskip | Tự bỏ khung hình
    ppsspp_frame_duplication | Lặp khung hình cho đủ 60 Hz
    ppsspp_detect_vsync_swap_interval | Nhận biết khi tốc độ khung hình đổi
    ppsspp_inflight_frames | Đệm lệnh đồ họa | No buffer=Không đệm; Up to 1=Tối đa 1; Up to 2=Tối đa 2
    ppsspp_depth_raster | Che quầng sáng khi có vật chắn | default=Mặc định; low=Thấp; always_on=Luôn bật
    ppsspp_button_preference | Nút xác nhận | Cross=Nút X; Circle=Nút tròn
    ppsspp_analog_is_circular | Bù khác biệt cần tròn và cần vuông
    ppsspp_analog_deadzone | Vùng chết của cần analog | 0.0=0%; 0.05=5%; 0.10=10%; 0.15=15%; 0.20=20%; 0.25=25%; 0.30=30%; 0.35=35%; 0.40=40%; 0.45=45%; 0.50=50%
    ppsspp_analog_sensitivity | Tỉ lệ trục cần analog
    ppsspp_skip_buffer_effects | Bỏ hiệu ứng bộ đệm (nhanh, dễ lỗi hình)
    ppsspp_skip_gpu_readbacks | Bỏ đọc ngược từ GPU (nhanh, dễ lỗi hình)
    ppsspp_lower_resolution_for_effects | Giảm độ phân giải của hiệu ứng | Safe=An toàn; Balanced=Cân bằng; Aggressive=Mạnh tay
    ppsspp_texture_scaling_type | Kiểu phóng to vân bề mặt | xbrz=xBRZ; hybrid=Lai; bicubic=Bicubic; hybrid_bicubic=Lai + Bicubic
    ppsspp_texture_scaling_level | Mức phóng to vân bề mặt
    ppsspp_texture_deposterize | Làm mượt dải màu vân bề mặt
    ppsspp_texture_shader | Hiệu ứng vân bề mặt (shader)
    ppsspp_texture_anisotropic_filtering | Lọc bất đẳng hướng
    ppsspp_texture_filtering | Lọc vân bề mặt | Auto max quality=Tự động, đẹp nhất
    ppsspp_smart_2d_texture_filtering | Lọc thông minh cho hình 2D
    ppsspp_texture_replacement | Thay vân bề mặt bằng gói riêng
    ppsspp_vr_mode | Chế độ VR | Stereoscopic=Nổi 3D
    ppsspp_enable_wlan | Bật mạng WLAN (thử nghiệm, có thể lỗi game)
    ppsspp_change_mac_address# | Địa chỉ MAC: ký tự thứ #
    ppsspp_wlan_channel | Kênh WLAN
    ppsspp_enable_builtin_pro_ad_hoc_server | Bật máy chủ Ad Hoc có sẵn
    ppsspp_change_pro_ad_hoc_server_address | Máy chủ Ad Hoc | IP address=Tự nhập IP
    ppsspp_pro_ad_hoc_server_address# | IP máy chủ Ad Hoc: chữ số thứ #
    ppsspp_enable_upnp | Bật UPnP (cần vài giây để dò)
    ppsspp_upnp_use_original_port | UPnP dùng cổng gốc (bật để hợp với PSP)
    ppsspp_port_offset | Dời số cổng (0 để hợp với PSP)
    ppsspp_minimum_timeout | Thời gian chờ tối thiểu (ms, 0 là mặc định)
    ppsspp_forced_first_connect | Ép kết nối lần đầu (vào nhanh hơn)
"""

/** NDS (melonDS DS). */
private val MELONDS = """
    melonds_mic_input | Nguồn micro | silence=Im lặng; blow=Tiếng thổi; noise=Tiếng ồn; microphone=Micro thật
    melonds_mic_input_active | Cách bật micro | hold=Giữ nút; toggle=Bấm để bật, tắt; always=Luôn bật
    melonds_audio_bitdepth | Độ sâu âm thanh | 10bit=10 bit; 16bit=16 bit
    melonds_audio_interpolation | Nội suy âm thanh | cosine=Cosin; cubic=Bậc ba; gaussian=Gauss
    melonds_jit_enable | Bật JIT – tăng tốc (mở lại game)
    melonds_jit_block_size | JIT: Cỡ khối
    melonds_jit_branch_optimisations | JIT: Tối ưu rẽ nhánh
    melonds_jit_literal_optimisations | JIT: Tối ưu hằng số
    melonds_jit_fast_memory | JIT: Truy cập bộ nhớ nhanh
    melonds_firmware_wfc_dns | Máy chủ chơi mạng (DNS) | 178.62.43.212=Kaeru WFC; 172.104.88.237=AltWFC; 95.217.77.181=Wiimmfi; 0.0.0.0=DNS mặc định; default=Giữ nguyên
    melonds_firmware_language | Ngôn ngữ máy NDS | auto=Theo máy; en=Tiếng Anh; ja=Tiếng Nhật; fr=Tiếng Pháp; de=Tiếng Đức; it=Tiếng Ý; es=Tiếng Tây Ban Nha; default=Giữ nguyên
    melonds_firmware_username | Tên người chơi trong máy NDS | guess_username=Tự đoán; existing_username=Giữ nguyên
    melonds_firmware_favorite_color | Màu yêu thích trong máy NDS | 0=Xám; 1=Nâu; 2=Đỏ; 3=Hồng nhạt; 4=Cam; 5=Vàng; 6=Vàng chanh; 7=Lục nhạt; 8=Lục đậm; 9=Ngọc lam; 10=Lam nhạt; 11=Lam; 12=Lam đậm; 13=Tím đậm; 14=Tím nhạt; 15=Hồng đậm; default=Giữ nguyên
    melonds_firmware_birth_month | Sinh nhật trong máy NDS: tháng | default=Giữ nguyên; *=Tháng *
    melonds_firmware_birth_day | Sinh nhật trong máy NDS: ngày | default=Giữ nguyên
    melonds_firmware_enable_alarm | Bật báo thức của máy NDS | default=Giữ nguyên
    melonds_firmware_alarm_hour | Báo thức của máy NDS: giờ | default=Giữ nguyên; *=* giờ
    melonds_firmware_alarm_minute | Báo thức của máy NDS: phút | default=Giữ nguyên; *=* phút
    melonds_network_mode | Chế độ mạng | indirect=Gián tiếp; direct=Trực tiếp
    melonds_direct_network_interface | Cổng mạng (chế độ trực tiếp)
    melonds_mac_address_mode | Nguồn địa chỉ MAC | firmware=Theo firmware; from-username=Theo tên người chơi
    melonds_show_unsupported_features | Báo khi game dùng tính năng chưa hỗ trợ
    melonds_show_bios_warnings | Báo khi tệp BIOS có vấn đề
    melonds_show_current_layout | Hiện tên bố cục màn hình đang dùng
    melonds_show_mic_state | Hiện trạng thái micro của máy
    melonds_show_camera_state | Hiện trạng thái camera của máy
    melonds_show_lid_state | Hiện trạng thái gập máy
    melonds_show_sensor_reading | Hiện số đo cảm biến
    melonds_show_pointer_coordinates | Hiện tọa độ con trỏ
    melonds_show_cursor | Lúc hiện con trỏ | disabled=Không hiện; touching=Khi chạm; timeout=Hiện rồi tự ẩn; always=Luôn hiện
    melonds_cursor_timeout | Con trỏ tự ẩn sau | *=* giây
    melonds_touch_mode | Kiểu chạm màn hình | joystick=Cần analog; touch=Chạm
    melonds_joystick_cursor_deadzone | Con trỏ bằng cần: Vùng chết | *=*%
    melonds_joystick_cursor_maxspeed | Con trỏ bằng cần: Tốc độ tối đa
    melonds_joystick_cursor_response | Con trỏ bằng cần: Kiểu tăng tốc | 100=Tuyến tính; 200=Bậc hai
    melonds_joystick_cursor_speedup | Con trỏ bằng cần: Hệ số khi giữ nút | *=*%
    melonds_hybrid_ratio | Bố cục lai: Tỉ lệ màn lớn/nhỏ | 2=2:1; 3=3:1
    melonds_hybrid_small_screen | Bố cục lai: Màn nhỏ hiện gì | one=Màn còn lại; both=Cả hai màn
    melonds_opengl_filtering | Bố cục lai: Lọc màn lớn
    melonds_screen_gap | Khoảng cách giữa 2 màn hình | *=* px
    melonds_secondary_screen_scale | Cỡ màn hình phụ | *=*%
    melonds_secondary_screen_filtering | Lọc màn hình phụ
    melonds_number_of_screen_layouts | Số bố cục màn hình đang dùng
    melonds_threaded_renderer | Vẽ 3D đa luồng (mượt hơn)
    melonds_screen_layout# | Bố cục màn hình # | top-bottom=Trên / Dưới; bottom-top=Dưới / Trên; left-right=Trái / Phải; right-left=Phải / Trái; top=Chỉ màn trên; bottom=Chỉ màn dưới; largescreen-top=Màn trên lớn; largescreen-bottom=Màn dưới lớn; flipped-largescreen-top=Màn trên lớn, đảo bên; flipped-largescreen-bottom=Màn dưới lớn, đảo bên; hybrid-top=Lai (màn trên lớn); hybrid-bottom=Lai (màn dưới lớn); flipped-hybrid-top=Lai đảo bên (trên lớn); flipped-hybrid-bottom=Lai đảo bên (dưới lớn); rotate-left=Xoay trái; rotate-right=Xoay phải; rotate-180=Lộn ngược
    melonds_console_mode | Loại máy (DS / DSi) | ds=DS; dsi=DSi (thử nghiệm)
    melonds_sysfile_mode | Nguồn BIOS/Firmware của máy | native=Tệp của máy thật; builtin=Có sẵn trong lõi
    melonds_firmware_nds_path | Tệp firmware DS | /notfound=Chưa có
    melonds_firmware_dsi_path | Tệp firmware DSi | /notfound=Chưa có
    melonds_dsi_nand_path | Tệp NAND của DSi | /auto=Tự động; /notfound=Chưa có
    melonds_boot_mode | Cách khởi động | direct=Vào thẳng game; native=Qua màn hình máy NDS
    melonds_dsi_sdcard | DSi: Thẻ SD ảo
    melonds_dsi_sdcard_readonly | DSi: Thẻ SD chỉ đọc
    melonds_dsi_sdcard_sync_sdcard_to_host | DSi: Chép thẻ SD ra máy
    melonds_homebrew_sdcard | Thẻ SD ảo
    melonds_homebrew_readonly | Thẻ SD ảo chỉ đọc
    melonds_homebrew_sync_sdcard_to_host | Chép thẻ SD ảo ra máy
    melonds_battery_update_interval | Bao lâu cập nhật mức pin | *=* giây
    melonds_ds_battery_ok_threshold | Báo pin yếu khi dưới | 0=Không báo; 100=Luôn báo; *=*%
    melonds_slot2_device | Thiết bị ở khe GBA (Slot 2) | rumble-pak=Rumble Pak (rung); expansion-pak=Thẻ thêm bộ nhớ; solar1=Cảm biến nắng (Boktai 1); solar2=Cảm biến nắng (Boktai 2); solar3=Cảm biến nắng (Boktai 3); motion-pak-homebrew=Motion Pak (homebrew); motion-pak-retail=Motion Pack
    melonds_rumble_intensity | Độ mạnh khi rung | 0=Tắt; 6554=10%; 13107=20%; 19661=30%; 26214=40%; 32768=50%; 39321=60%; 45875=70%; 52428=80%; 58982=90%; 65535=100%
    melonds_rumble_type | Mô tơ rung | both=Cả hai; strong=Chỉ mô tơ mạnh; weak=Chỉ mô tơ nhẹ
    melonds_solar_sensor_host_sensor | Dùng cảm biến ánh sáng của máy
    melonds_start_time_mode | Giờ trong máy NDS | real=Giờ thật; sync=Đồng bộ; relative=Lệch so với giờ thật; absolute=Tự đặt
    melonds_start_time_relative_year_offset | Lệch giờ: số năm
    melonds_start_time_relative_day_offset | Lệch giờ: số ngày
    melonds_start_time_relative_hour_offset | Lệch giờ: số giờ
    melonds_start_time_relative_minute_offset | Lệch giờ: số phút
    melonds_start_time_absolute_year | Giờ tự đặt: năm
    melonds_start_time_absolute_month | Giờ tự đặt: tháng
    melonds_start_time_absolute_day | Giờ tự đặt: ngày
    melonds_start_time_absolute_hour | Giờ tự đặt: giờ
    melonds_start_time_absolute_minute | Giờ tự đặt: phút
    melonds_start_time_absolute_second | Giờ tự đặt: giây
    melonds_render_mode | Cách vẽ 3D (phần mềm / OpenGL) | software=Phần mềm; opengl=OpenGL; compute=OpenGL (Compute)
    melonds_opengl_resolution | Độ phân giải nội bộ (nét hơn, nặng hơn) | *=*x
    melonds_opengl_better_polygons | OpenGL: Chia đa giác chính xác hơn
    melonds_compute_hires_coordinates | OpenGL: Tọa độ độ phân giải cao
"""

/** PS1 (PCSX ReARMed). */
private val PCSX = """
    pcsx_rearmed_region | Vùng máy | NTSC=NTSC (Mỹ, Nhật); PAL=PAL (châu Âu)
    pcsx_rearmed_bios | BIOS dùng | HLE=Giả lập (HLE)
    pcsx_rearmed_show_bios_bootlogo | Hiện tên và logo BIOS lúc mở | enabled_no_pcsx=Bật, bỏ chữ PCSX
    pcsx_rearmed_memcard1 | Thẻ nhớ 1 (mở lại game) | libretro=Mặc định; serial=Riêng từng mã game; shared=Chung mọi game; none=Không gắn
    pcsx_rearmed_memcard2 | Thẻ nhớ 2 | serial=Riêng từng mã game; shared=Chung mọi game; none=Không gắn
    pcsx_rearmed_cd_readahead | Đọc trước đĩa CD
    pcsx_rearmed_drc | Biên dịch động (tăng tốc)
    pcsx_rearmed_drc_thread | Biên dịch động trên luồng riêng
    pcsx_rearmed_psxclock | Tốc độ CPU của PS1 | auto=Tự động; *=*%
    pcsx_rearmed_dithering | Chấm hòa màu (dithering) | force=Luôn bật
    pcsx_rearmed_gpu_thread_rendering | Vẽ hình trên luồng riêng
    pcsx_rearmed_frameskip_type | Bỏ khung hình (tăng tốc máy yếu) | auto_threshold=Tự động theo ngưỡng; fixed_interval=Đều đặn
    pcsx_rearmed_frameskip_threshold | Ngưỡng bỏ khung hình | *=*%
    pcsx_rearmed_frameskip_interval | Số khung hình bỏ mỗi lần
    pcsx_rearmed_display_fps_v2 | Hiện FPS bên trong game | extra=Chi tiết
    pcsx_rearmed_display_info | Hiện thông báo của lõi
    pcsx_rearmed_fractional_framerate | Dùng tốc độ khung hình lẻ
    pcsx_rearmed_alt_flip | Lúc đọc khung hình | early=Sớm; late=Muộn
    pcsx_rearmed_rgb32_output | Xuất màu RGB32
    pcsx_rearmed_scale_hires | Thu nhỏ hình độ phân giải cao
    pcsx_rearmed_gpu_slow_llists | GPU: Xử lý danh sách liên kết kiểu chậm
    pcsx_rearmed_show_overscan | GPU: Hiện phần rìa ngang
    pcsx_rearmed_screen_centering | GPU: Căn giữa màn hình | game=Theo game; borderless=Không viền; manual=Tự chỉnh
    pcsx_rearmed_screen_centering_x | GPU: Tự chỉnh vị trí ngang
    pcsx_rearmed_screen_centering_y | GPU: Tự chỉnh vị trí dọc
    pcsx_rearmed_screen_centering_h_adj | GPU: Tự chỉnh chiều cao
    pcsx_rearmed_neon_interlace_enable_v2 | GPU: Hiện hình xen kẽ dòng
    pcsx_rearmed_neon_enhancement_enable | GPU: Tăng độ phân giải | width=Chỉ chiều ngang; height=Chỉ chiều dọc
    pcsx_rearmed_neon_enhancement_no_main | GPU: Tăng độ phân giải kiểu nhanh (dễ lỗi)
    pcsx_rearmed_show_gpu_peops_settings | Hiện cài đặt nâng cao của GPU P.E.Op.S.
    pcsx_rearmed_gpu_peops_expand_screen_width | GPU: Mở rộng chiều ngang
    pcsx_rearmed_gpu_peops_ignore_brightness | GPU: Bỏ qua màu độ sáng
    pcsx_rearmed_gpu_peops_disable_coord_check | GPU: Tắt kiểm tra tọa độ
    pcsx_rearmed_show_gpu_unai_settings | Hiện cài đặt nâng cao của GPU UNAI
    pcsx_rearmed_gpu_unai_old_renderer | GPU: Dùng bộ vẽ cũ
    pcsx_rearmed_gpu_unai_blending | GPU: Hòa màu vân bề mặt
    pcsx_rearmed_gpu_unai_skipline | GPU: Bỏ cách một dòng
    pcsx_rearmed_gpu_unai_lighting | GPU: Hiệu ứng ánh sáng
    pcsx_rearmed_gpu_unai_fast_lighting | GPU: Ánh sáng kiểu nhanh
    pcsx_rearmed_spu_reverb | Hiệu ứng vang âm
    pcsx_rearmed_spu_interpolation | Nội suy âm thanh | simple=Đơn giản; gaussian=Gauss; cubic=Bậc ba
    pcsx_rearmed_nocdaudio | Nhạc từ đĩa CD
    pcsx_rearmed_noxadecoding | Giải mã âm thanh XA
    pcsx_rearmed_spu_thread | Xử lý âm thanh trên luồng riêng
    pcsx_rearmed_show_input_settings | Hiện cài đặt điều khiển
    pcsx_rearmed_analog_axis_modifier | Hình giới hạn của cần analog | circle=Tròn; square=Vuông
    pcsx_rearmed_vibration | Rung
    pcsx_rearmed_analog_combo | Tổ hợp bật, tắt cần analog DualShock | l1+r1+select=L1 + R1 + Select; l1+r1+start=L1 + R1 + Start; l1+r1+l3=L1 + R1 + L3; l1+r1+r3=L1 + R1 + R3; l3+r3=L3 + R3
    pcsx_rearmed_multitap | Bộ chia nhiều tay cầm (Multitap) | port 1=Cổng 1; port 2=Cổng 2; ports 1 and 2=Cổng 1 và 2
    pcsx_rearmed_negcon_deadzone | NeGcon: Vùng chết khi xoay | *=*%
    pcsx_rearmed_negcon_response | NeGcon: Kiểu phản hồi khi xoay | quadratic=Bậc hai; cubic=Bậc ba
    pcsx_rearmed_input_sensitivity | Độ nhạy chuột
    pcsx_rearmed_crosshair1 | Tâm ngắm súng, người chơi 1 | green=Xanh lá
    pcsx_rearmed_crosshair2 | Tâm ngắm súng, người chơi 2 | green=Xanh lá
    pcsx_rearmed_konamigunadjustx | Súng Konami: Lệch ngang
    pcsx_rearmed_konamigunadjusty | Súng Konami: Lệch dọc
    pcsx_rearmed_gunconadjustx | Guncon: Lệch ngang
    pcsx_rearmed_gunconadjusty | Guncon: Lệch dọc
    pcsx_rearmed_gunconadjustratiox | Guncon: Độ nhạy ngang
    pcsx_rearmed_gunconadjustratioy | Guncon: Độ nhạy dọc
    pcsx_rearmed_icache_emulation | Giả lập bộ đệm lệnh
    pcsx_rearmed_exception_emulation | Giả lập ngoại lệ và điểm dừng
    pcsx_rearmed_cd_turbo | Đọc đĩa CD nhanh
    pcsx_rearmed_nocompathacks | Tắt tự sửa tương thích
    pcsx_rearmed_nolddelay | Tăng tốc: Bỏ độ trễ đường ống lệnh (dễ lỗi)
    pcsx_rearmed_nosmccheck | Tăng tốc: Bỏ kiểm tra SMC (dễ lỗi)
    pcsx_rearmed_gteregsunneeded | Tăng tốc: Coi thanh ghi GTE là không cần (dễ lỗi)
    pcsx_rearmed_nogteflags | Tăng tốc: Bỏ cờ GTE (dễ lỗi)
    pcsx_rearmed_nostalls | Bỏ thời gian chờ của CPU và GTE
"""

/** Game Boy, Game Boy Color (Gambatte). */
private val GAMBATTE = """
    gambatte_gb_colorization | Tô màu cho game Game Boy | internal=Bảng màu có sẵn; custom=Tự chọn
    gambatte_gb_internal_palette | Bảng màu có sẵn
    gambatte_gb_palette_twb64_# | Bảng màu TWB64, gói #
    gambatte_gb_palette_pixelshift_# | Bảng màu PixelShift, gói #
    gambatte_gbc_color_correction | Chỉnh màu giống màn hình máy thật | GBC only=Chỉ game GBC; always=Luôn bật
    gambatte_gbc_color_correction_mode | Kiểu chỉnh màu | accurate=Chính xác; fast=Nhanh
    gambatte_gbc_frontlight_position | Chỉnh màu: Vị trí đèn | central=Ở giữa; above screen=Trên màn hình; below screen=Dưới màn hình
    gambatte_dark_filter_level | Làm tối màn hình | *=*%
    gambatte_mix_frames | Hòa các khung hình liền nhau | mix=Đơn giản; lcd_ghosting=Bóng mờ LCD (kỹ); lcd_ghosting_fast=Bóng mờ LCD (nhanh)
    gambatte_audio_resampler | Cách lấy mẫu âm thanh | sinc=Sinc; cc=Cosin
    gambatte_gb_hwmode | Giả lập đời máy (mở lại game)
    gambatte_gb_bootloader | Dùng đoạn mở đầu của máy thật (mở lại game)
    gambatte_up_down_allowed | Cho bấm hai hướng ngược nhau
    gambatte_turbo_period | Nhịp của nút bấm nhanh
    gambatte_rumble_level | Độ mạnh khi rung
    gambatte_show_gb_link_settings | Hiện cài đặt nối máy
    gambatte_gb_link_mode | Nối máy | Not Connected=Không nối; Network Server=Làm máy chủ; Network Client=Nối tới máy chủ; Link Cable=Cáp nối
    gambatte_gb_link_network_port | Nối máy: Cổng mạng
    gambatte_gb_link_network_server_ip_# | Nối máy: IP máy chủ, chữ số thứ #
"""

/** SNES (Snes9x). */
private val SNES9X = """
    snes9x_region | Vùng máy (mở lại game) | ntsc=NTSC (Mỹ, Nhật); pal=PAL (châu Âu)
    snes9x_aspect | Tỉ lệ khung hình | 4:3 scaled=4:3 phóng vừa; uncorrected=Giữ nguyên; ntsc=NTSC; pal=PAL
    snes9x_overscan | Cắt rìa màn hình | 12_pixels=12 điểm ảnh; 16_pixels=16 điểm ảnh
    snes9x_mode7_hires | Mode 7 HD: Độ nét
    snes9x_mode7_hires_bilinear | Mode 7 HD: Lọc làm mịn | stable=Ổn định; smooth=Mịn
    snes9x_hires_blend | Hòa màu chế độ nét cao | merge=Gộp; blur=Làm mờ
    snes9x_blargg | Giả màn hình TV (NTSC) | monochrome=Đơn sắc; rf=RF; composite=Composite; s-video=S-Video; rgb=RGB
    snes9x_audio_interpolation | Nội suy âm thanh | gaussian=Gauss; cubic=Bậc ba; sinc=Sinc
    snes9x_up_down_allowed | Cho bấm hai hướng ngược nhau
    snes9x_overclock_superfx | Ép xung chip SuperFX
    snes9x_superfx_timing | Cách tính giờ SuperFX (thử nghiệm)
    snes9x_msu1_enhanced_audio | Âm thanh MSU-1 nâng cao
    snes9x_overclock_cycles | Giảm giật chậm (dễ lỗi) | light=Nhẹ; compatible=Vừa; max=Tối đa
    snes9x_reduce_sprite_flicker | Giảm nhấp nháy hình (dễ lỗi)
    snes9x_randomize_memory | Xáo ngẫu nhiên bộ nhớ (dễ lỗi)
    snes9x_block_invalid_vram_access | Chặn truy cập VRAM sai
    snes9x_echo_buffer_hack | Sửa bộ đệm vang âm (chỉ cho bản hack cũ)
    snes9x_show_lightgun_settings | Hiện cài đặt súng bắn hình
    snes9x_lightgun_mode | Súng: Cách ngắm | Lightgun=Súng; Touchscreen=Chạm màn hình
    snes9x_superscope_reverse_buttons | Super Scope: Đảo nút bắn
    snes9x_superscope_crosshair | Super Scope: Tâm ngắm
    snes9x_superscope_color | Super Scope: Màu tâm ngắm
    snes9x_justifier1_crosshair | Justifier 1: Tâm ngắm
    snes9x_justifier1_color | Justifier 1: Màu tâm ngắm
    snes9x_justifier2_crosshair | Justifier 2: Tâm ngắm
    snes9x_justifier2_color | Justifier 2: Màu tâm ngắm
    snes9x_rifle_crosshair | Súng M.A.C.S.: Tâm ngắm
    snes9x_rifle_color | Súng M.A.C.S.: Màu tâm ngắm
    snes9x_show_advanced_av_settings | Hiện cài đặt hình và tiếng nâng cao
    snes9x_layer_5 | Hiện lớp nhân vật (sprite)
    snes9x_layer_# | Hiện lớp hình #
    snes9x_gfx_transp | Hiệu ứng trong suốt
    snes9x_sndchan_volume_# | Âm lượng kênh # | *=*%
"""

/** NES (FCEUmm). */
private val FCEUMM = """
    fceumm_region | Vùng máy | NTSC=NTSC (Mỹ, Nhật); PAL=PAL (châu Âu)
    fceumm_game_genie | Gắn Game Genie (mở lại game)
    fceumm_show_adv_system_options | Hiện cài đặt máy nâng cao
    fceumm_show_adv_sound_options | Hiện cài đặt âm thanh nâng cao
    fceumm_aspect | Tỉ lệ khung hình
    fceumm_overscan | Cắt rìa màn hình
    fceumm_overscan_h_left | Cắt rìa trái
    fceumm_overscan_h_right | Cắt rìa phải
    fceumm_overscan_v_top | Cắt rìa trên
    fceumm_overscan_v_bottom | Cắt rìa dưới
    fceumm_palette | Bảng màu | default=Mặc định
    fceumm_ntsc_filter | Giả màn hình TV (NTSC) | composite=Composite; svideo=S-Video; rgb=RGB; monochrome=Đơn sắc
    fceumm_hdpacks | Gói hình HD (mở lại game)
    fceumm_sndrate_hint | Tần số lấy mẫu âm thanh
    fceumm_sndquality | Chất lượng âm thanh | Low=Thấp; High=Cao; Very High=Rất cao
    fceumm_sndlowpass | Lọc âm thanh kiểu cáp RF
    fceumm_removetrianglenoise | Giảm tiếng lụp bụp kênh Triangle
    fceumm_reducedmcpopping | Giảm tiếng lụp bụp kênh DMC
    fceumm_sndstereodelay | Hiệu ứng âm thanh nổi
    fceumm_swapduty | Đổi chu kỳ xung âm thanh
    fceumm_sndvolume | Âm lượng chung
    fceumm_apu_1 | Kênh âm thanh 1 (Square 1)
    fceumm_apu_2 | Kênh âm thanh 2 (Square 2)
    fceumm_apu_3 | Kênh âm thanh 3 (Triangle)
    fceumm_apu_4 | Kênh âm thanh 4 (Noise)
    fceumm_apu_5 | Kênh âm thanh 5 (PCM)
    fceumm_apu_fds | Âm lượng kênh FDS
    fceumm_apu_s5b | Âm lượng kênh S5B
    fceumm_apu_n163 | Âm lượng kênh N163
    fceumm_apu_vrc6 | Âm lượng kênh VRC6
    fceumm_apu_vrc7 | Âm lượng kênh VRC7
    fceumm_apu_mmc5 | Âm lượng kênh MMC5
    fceumm_turbo_enable | Nút bấm nhanh | Player 1=Người chơi 1; Player 2=Người chơi 2; Both=Cả hai
    fceumm_turbo_delay | Độ trễ của nút bấm nhanh (số khung)
    fceumm_zapper_mode | Súng Zapper: Cách ngắm | clightgun=Súng có tâm ngắm; stlightgun=Súng kiểu Sequential Targets; touchscreen=Chạm màn hình
    fceumm_show_crosshair | Súng Zapper: Hiện tâm ngắm
    fceumm_zapper_tolerance | Súng Zapper: Dung sai
    fceumm_zapper_trigger | Súng Zapper: Đảo tín hiệu cò
    fceumm_zapper_sensor | Súng Zapper: Đảo tín hiệu cảm biến
    fceumm_arkanoid_mode | Tay cầm Arkanoid: Cách điều khiển | abs_mouse=Chuột tuyệt đối; stelladaptor=Stelladaptor; touchscreen=Chạm màn hình
    fceumm_mouse_sensitivity | Độ nhạy chuột
    fceumm_up_down_allowed | Cho bấm hai hướng ngược nhau
    fceumm_nospritelimit | Bỏ giới hạn số hình trên một dòng
    fceumm_overclocking | Ép xung
    fceumm_ramstate | RAM lúc bật máy (mở lại game) | fill ${'$'}ff=Điền ${'$'}FF; fill ${'$'}00=Điền ${'$'}00
"""

/** Mega Drive, Master System, Game Gear (Genesis Plus GX). */
private val GENESIS = """
    genesis_plus_gx_system_hw | Đời máy
    genesis_plus_gx_region_detect | Vùng máy | ntsc-u=Mỹ (NTSC-U); pal=Châu Âu (PAL); ntsc-j=Nhật (NTSC-J)
    genesis_plus_gx_vdp_mode | Ép tần số hình | 60hz=60 Hz; 50hz=50 Hz
    genesis_plus_gx_bios | Đoạn mở đầu của máy (boot ROM)
    genesis_plus_gx_system_bram | Mega CD: Bộ nhớ save (mở lại game) | per bios=Theo BIOS; per game=Riêng từng game
    genesis_plus_gx_cart_bram | Mega CD: Băng nhớ phụ (mở lại game) | per cart=Theo băng; per game=Riêng từng game
    genesis_plus_gx_cart_size | Mega CD: Cỡ băng nhớ phụ (mở lại game)
    genesis_plus_gx_add_on | Bộ gắn CD cho Mega Drive (mở lại game) | sega/mega cd=Mega CD; megasd=MegaSD
    genesis_plus_gx_lock_on | Băng gắn chồng | game genie=Game Genie; action replay (pro)=Action Replay (Pro); sonic & knuckles=Sonic & Knuckles
    genesis_plus_gx_aspect_ratio | Tỉ lệ khung hình | Uncorrected=Giữ nguyên
    genesis_plus_gx_overscan | Hiện viền | top/bottom=Trên và dưới; left/right=Trái và phải; full=Cả bốn phía
    genesis_plus_gx_left_border | Master System: Ẩn viền bên | left border=Viền trái; left & right borders=Cả hai bên
    genesis_plus_gx_gg_extra | Game Gear: Mở rộng màn hình
    genesis_plus_gx_blargg_ntsc_filter | Giả màn hình TV (NTSC) | monochrome=Đơn sắc; composite=Composite; svideo=S-Video; rgb=RGB
    genesis_plus_gx_lcd_filter | Bóng mờ kiểu màn LCD
    genesis_plus_gx_render | Chế độ xen kẽ dòng 2 | single field=Một trường; double field=Hai trường
    genesis_plus_gx_frameskip | Bỏ khung hình (tăng tốc máy yếu) | manual=Tự chỉnh
    genesis_plus_gx_frameskip_threshold | Ngưỡng bỏ khung hình | *=*%
    genesis_plus_gx_ym2413 | Master System: Nhạc FM (YM2413)
    genesis_plus_gx_ym2413_core | Master System: Cách giả lập nhạc FM | mame=MAME; nuked=Nuked
    genesis_plus_gx_ym2612 | Mega Drive: Cách giả lập nhạc FM
    genesis_plus_gx_sound_output | Xuất âm thanh | stereo=Hai kênh; mono=Một kênh
    genesis_plus_gx_audio_filter | Lọc âm thanh | low-pass=Lọc tiếng cao; EQ=Chỉnh âm sắc
    genesis_plus_gx_lowpass_range | Mức lọc tiếng cao | *=*%
    genesis_plus_gx_psg_preamp | Âm lượng PSG
    genesis_plus_gx_fm_preamp | Âm lượng FM
    genesis_plus_gx_cdda_volume | Âm lượng nhạc CD
    genesis_plus_gx_pcm_volume | Âm lượng PCM
    genesis_plus_gx_audio_eq_low | Âm trầm
    genesis_plus_gx_audio_eq_mid | Âm trung
    genesis_plus_gx_audio_eq_high | Âm cao
    genesis_plus_gx_gun_input | Súng: Cách ngắm | lightgun=Súng; touchscreen=Chạm màn hình
    genesis_plus_gx_gun_cursor | Súng: Hiện tâm ngắm
    genesis_plus_gx_invert_mouse | Đảo trục dọc của chuột
    genesis_plus_gx_no_sprite_limit | Bỏ giới hạn số hình trên một dòng
    genesis_plus_gx_enhanced_vscroll | Cuộn dọc theo ô mượt hơn
    genesis_plus_gx_enhanced_vscroll_limit | Giới hạn cuộn dọc theo ô
    genesis_plus_gx_overclock | Tốc độ CPU | *=*%
    genesis_plus_gx_addr_error | Lỗi địa chỉ của CPU 68K
    genesis_plus_gx_cd_latency | Giả độ trễ đọc đĩa CD
    genesis_plus_gx_cd_precache | Nạp trước cả đĩa CD
    genesis_plus_gx_show_advanced_audio_settings | Hiện âm lượng từng kênh (mở lại bảng này)
    genesis_plus_gx_psg_channel_#_volume | Âm lượng PSG, kênh # | *=*%
    genesis_plus_gx_md_channel_#_volume | Âm lượng FM Mega Drive, kênh # | *=*%
    genesis_plus_gx_sms_fm_channel_#_volume | Âm lượng FM Master System, kênh # | *=*%
"""
