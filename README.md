# VCamera

Reklamsız, çevrimdışı çekim yapabilen Android kamera ve video düzenleyici. Android 10+.

- Açılışta arka kamera; Galeri düğmesinden medya ve video düzenleyici.
- Animasyonlu menüler, ekran geçişleri, çekim kontrolleri ve geçici yakınlaştırma göstergesi (1.0× için 1 saniye, diğer değerler için 3 saniye).
- Ultra geniş lens: CameraX doğal minimum zoom veya erişilebilir ayrı arka lens. Gerçek donanım oranı gösterilir; 0.5x zorlanmaz. Ayrı lens geçişi kayıt öncesinde yapılır.
- Ön/arka kamera, sürekli LED kontrolü, fotoğraf/video, geri sayım, yakınlaştırma.
- Kayıt oranı: 9:16, 1:1, 16:9, 3:4, 4:3, 4:5, 2:3, 21:9 ve tam ekran. CameraX viewport ile çıktı kırpma.
- 720p / 1080p / 4K, FPS ve sabitleme tercihleri (donanım desteğine bağlı).
- Bir videodan birden fazla zaman aralığı seçip tek MP4 olarak dışa aktar. Orijinal dosya korunur.
- Galeriye MediaStore üzerinden kayıt. İnternet yalnızca GitHub sürüm kontrolü ve APK güncellemesi için kullanılır.

## Flaş uyumluluğu
Arka kamera için CameraControl.enableTorch kullanılır. Ön kamera varsayılan olarak tek başına ve yüksek çözünürlük tercihiyle açılır. Flaş için önce sistem LED çağrısı denenir; desteklenen eşzamanlı kamera cihazlarında ikinci kamera üzerinden LED kontrolü kullanılır. Kayıt sırasında doğrudan LED açılamıyorsa çekimden önce ayarlardaki Ön kamera flaş uyumluluğu açılabilir. Donanım/üretici engeli varsa uygulama hata bildirir; root gerektirmez. A34 üzerinde fiziksel cihaz testi gerekli.

## Derleme
JDK 17, Gradle 8.11.1, Android SDK 36. `gradle :app:assembleDebug`.
GitHub Actions, VCAMERA_SIGNING isimli repo secret içinde saklanan kalıcı anahtarla release APK imzalar. Anahtar değişmemelidir. Eski debug imzalı sürümden geçişte bir defa kaldırıp yeniden yüklemek gerekebilir. Sonraki sürümler uygulama içinden kontrol edilir, Android kurulum onayıyla yüklenir. Kaynak lisansı ayrıca belirlenmelidir.
