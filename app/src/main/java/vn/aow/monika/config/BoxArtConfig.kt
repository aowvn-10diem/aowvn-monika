package vn.aow.monika.config

import kotlinx.serialization.Serializable

/**
 * Nguồn ảnh bìa (kho libretro-thumbnails), thử theo thứ tự. `{repo}` = tên kho, `{repo_}` = tên kho đổi dấu cách
 * thành "_", `{name}` = tên ảnh. Danh sách tên là tệp tĩnh (DAT của libretro-database), không gọi API có hạn mức.
 */
@Serializable
data class BoxArtConfig(
    val imageSources: List<String> = listOf(
        "https://raw.githubusercontent.com/libretro-thumbnails/{repo_}/master/Named_Boxarts/{name}.png",
        "https://thumbnails.libretro.com/{repo}/Named_Boxarts/{name}.png",
    ),
    val nameSources: List<String> = listOf(
        "https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/redump/{repo}.dat",
        "https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/no-intro/{repo}.dat",
        "https://cdn.jsdelivr.net/gh/libretro/libretro-database@master/metadat/redump/{repo}.dat",
        "https://cdn.jsdelivr.net/gh/libretro/libretro-database@master/metadat/no-intro/{repo}.dat",
        "https://thumbnails.libretro.com/{repo}/Named_Boxarts/",
    ),
)
