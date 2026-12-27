# Özel kaplama skinleri

OneMEmu'da özel skinler, mevcut OneMEmu konsol skinlerinin üzerine bindirilen şeffaf overlay paketleridir. Base skin'in ekran, D-pad ve düğme geometrisi kullanılır; özel skin tam bir kontrol layout'u değiştirmez.

## Kolay oluşturma

**Ayarlar → Kontroller → Özel kaplama skinleri → Özel skin oluştur** seçeneğiyle rehberli akış açılır:

1. Konsol seç (`NES`, `SNES`, `GB`, `GBC`, `GBA`) veya `Tümü` seç.
2. Ekran oranını seç: `9:16`, `9:19,5`, `3:4`, `16:9`, `19,5:9` veya `4:3`.
3. Gallery’den PNG, WebP veya JPEG seç.

Uygulama görseli seçilen orana göre ortalanarak kırpar, otomatik olarak PNG’ye çevirir, paketi oluşturur ve skin’i seçili hale getirir; ZIP veya JSON oluşturman gerekmez. Konsol seçimi base kaplamayı ve dokunma bölgelerini otomatik belirler; ayrı şablon adımı yoktur. Konsol bazlı skin yalnızca seçilen konsolda overlay olarak uygulanır; `Tümü` her konsolda uygulanabilir. PNG boyutu 8 MB sınırını aşarsa görsel otomatik olarak küçültülür. Şeffaf overlay için PNG veya WebP kullanmanı öneririz; şeffaf olmayan görsellerde oyun ekranı dışındaki alanlar kaplanır.

## Paket biçimi

Paket tek bir `.onememu-skin` (ZIP) dosyasıdır:

```text
skin.json
overlay.png              # PNG veya WebP
portrait.png             # opsiyonel dikey varyant
landscape.png            # opsiyonel yatay varyant
```

`skin.json` örneği:

```json
{
  "format": 1,
  "name": "Örnek SNES Overlay",
  "author": "OneMEmu",
  "platform": "SNES",
  "overlay": "overlay.png",
  "portrait": "portrait.png",
  "landscape": "landscape.png"
}
```

`overlay` alanı opsiyoneldir ve yazılmazsa `overlay.png` kullanılır; geçerli bir varsayılan overlay görseli yine de paket içinde bulunmalıdır. `platform` opsiyoneldir; `NES`, `SNES`, `GB`, `GBC` veya `GBA` yazılabilir ve overlay yalnızca o konsolda uygulanır. Yazılmazsa her konsolda kullanılabilir. `portrait` ve `landscape` opsiyoneldir; alan belirtilmemişse veya dosya eksik/bozuksa o yön için varsayılan overlay kullanılır. PNG ve WebP desteklenir.

## Overlay oranları

Rehberli oluşturmada kullanılabilen oranlar:

- Dikey: **9:16**, **9:19,5**, **3:4**
- Yatay: **16:9**, **19,5:9**, **4:3**

Görsel önce seçilen oranla ortalanarak kırpılır, sonra dikey **576×1024** ve yatay **1024×576** tuvallere center-crop ile yerleştirilir; `portrait.png` ve `landscape.png` varyantları otomatik oluşturulur. Renderer da overlay’i base skin’in hedef alanına center-crop ile doldurur; böylece farklı oranlarda overlay base geometri dışına taşmaz ve oyun ekranı her zaman kırpılmış kalır. En iyi hizalama için base skin oranını seç: dikey **576×1024 (9:16)**, yatay **1024×576 (16:9)**.

## Oluşturma ve paylaşım

```bash
python3 scripts/skin_pack.py extras/skins/onememu-snes /tmp/onememu-snes.onememu-skin
```

Kullanıcı paketi **Ayarlar → Kontroller → Özel kaplama skinleri** bölümünden içe aktarabilir. Skinler uygulamanın özel depolamasında UUID ile saklanır; bu sayede aynı isimli paketlerin çakışması önlenir. Paylaş butonu ZIP'i `ACTION_SEND` ile başka bir uygulamaya verir; sunucu gerekmez.

## Güvenlik sınırları

- Kök dizindeki `skin.json`, PNG ve WebP dosyaları kabul edilir; tek bir üst klasörün içine paketlenmiş ZIP'ler de desteklenir.
- Zip Slip, mutlak yol, backslash ve `..` yol geçişi girişleri reddedilir.
- En fazla 32 giriş, dosya başına 8 MB, paket başına 32 MB.
- Görsel boyutları en fazla 2048×2048 ve 4 milyon piksel (`scripts/skin_pack.py` de aynı sınırları kontrol eder).
- Overlay render sırasında bellek tasarrufu için en fazla 1280 boyut ve 2 milyon piksele indirilir.
- Bozuk JSON, eksik varsayılan overlay veya geçersiz görsel paketleri reddedilir; eksik opsiyonel varyantlar varsayılan overlay'e düşer.

OneMEmu'nun built-in spec'leri sabit kalır; overlay modelinde built-in template export'u uygulanmaz. Özel screen/dpad/buttons geometrisi bu sürümün kapsamı dışındadır.
