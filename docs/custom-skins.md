# Özel kaplama skinleri

OneMEmu'da özel skinler, mevcut OneMEmu konsol skinlerinin üzerine bindirilen şeffaf overlay paketleridir. Base skin'in ekran, D-pad ve düğme geometrisi kullanılır; özel skin tam bir kontrol layout'u değiştirmez.

## Kolay oluşturma

**Ayarlar → Kontroller → Özel kaplama skinleri → Görselden skin oluştur** seçeneğiyle gallery’den PNG, WebP veya JPEG seçebilirsin. Uygulama görseli otomatik olarak PNG’ye çevirir, paketi oluşturur ve skin’i seçili hale getirir; ZIP veya JSON oluşturman gerekmez. Şeffaf overlay için PNG veya WebP kullanmanı öneririz.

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
  "overlay": "overlay.png",
  "portrait": "portrait.png",
  "landscape": "landscape.png"
}
```

`overlay` alanı zorunludur; `portrait` ve `landscape` opsiyoneldir. Belirtilen varyant yoksa varsayılan overlay kullanılır. PNG ve WebP desteklenir.

## Oluşturma ve paylaşım

```bash
python3 scripts/skin_pack.py extras/skins/onememu-snes /tmp/onememu-snes.onememu-skin
```

Kullanıcı paketi **Ayarlar → Kontroller → Özel kaplama skinleri** bölümünden içe aktarabilir. Skinler uygulamanın özel depolamasında UUID ile saklanır; bu sayede aynı isimli paketlerin çakışması önlenir. Paylaş butonu ZIP'i `ACTION_SEND` ile başka bir uygulamaya verir; sunucu gerekmez.

## Güvenlik sınırları

- Yalnızca kök dizindeki `skin.json`, PNG ve WebP dosyaları kabul edilir.
- Zip Slip ve yol geçişi girişleri reddedilir.
- En fazla 32 giriş, dosya başına 8 MB, paket başına 32 MB.
- Görsel boyutları en fazla 2048×2048 ve 4 milyon piksel.
- Bozuk JSON, eksik overlay veya geçersiz görsel paketleri reddedilir.

OneMEmu'nun built-in spec'leri sabit kalır; overlay modelinde built-in template export'u uygulanmaz. Özel screen/dpad/buttons geometrisi bu sürümün kapsamı dışındadır.
