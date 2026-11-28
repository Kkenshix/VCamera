# VCamera

Reklamsız, internetsiz Android kamera ve video düzenleyici. Android 10+.

- Açılışta galeri, sistemden video seçme ve kamera.
- Ön/arka kamera, sürekli LED kontrolü, fotoğraf/video, geri sayım, yakınlaştırma.
- Kayıt oranı: 9:16, 1:1, 16:9, 3:4, 4:3, 4:5, 2:3, 21:9 ve tam ekran. CameraX viewport ile çıktı kırpma.
- 720p / 1080p / 4K, FPS ve sabitleme tercihleri (donanım desteğine bağlı).
- Bir videodan birden fazla zaman aralığı seçip tek MP4 olarak dışa aktar. Orijinal dosya korunur.
- Galeriye MediaStore üzerinden kayıt. Ağ izni yok.

## Flaş uyumluluğu
Arka kamera için CameraControl.enableTorch kullanılır. Ön kamera için önce sistem LED çağrısı denenir; desteklenen eşzamanlı kamera cihazlarında ikinci kamera üzerinden LED kontrolü kullanılır. Donanım/üretici engeli varsa uygulama hata bildirir; root gerektirmez. A34 üzerinde fiziksel cihaz testi gerekli.

## Derleme
JDK 17, Gradle 8.11.1, Android SDK 36. `gradle :app:assembleDebug`.
GitHub Actions başarılı olursa v1.0 release'e yüklenebilir debug-imzalı APK ekler. Debug anahtarı CI makinesinde üretildiği için farklı derlemeler arasında yükseltme imzası değişebilir. Kaynak lisansı ayrıca belirlenmelidir.
