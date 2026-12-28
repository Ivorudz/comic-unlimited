import UIKit

// Deja prolija una captura del lector de Marvel Comics: saca las franjas lisas de alrededor (el fondo negro,
// lo que tapa las otras viñetas y el margen de la hoja) para que quede solo el dibujo.
// Mira solo los colores de la foto ya sacada, no la página. Igual que CaptureTrim.kt de Android.

enum CaptureTrim {
    struct Box: Equatable { var left: Int; var top: Int; var right: Int; var bottom: Int }

    /// Una foto recién sacada.
    static let exact = 10
    /// Una foto ya guardada como JPG (los colores lisos quedan un poco manchados).
    static let saved = 20

    static func clean(_ image: UIImage, tolerance: Int = exact) -> UIImage {
        guard let source = image.cgImage, image.imageOrientation == .up else { return image }
        let width = source.width, height = source.height
        guard width > 50, height > 50 else { return image }
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let drawn = pixels.withUnsafeMutableBytes { raw -> Bool in
            guard let context = CGContext(data: raw.baseAddress, width: width, height: height, bitsPerComponent: 8,
                                          bytesPerRow: width * 4, space: CGColorSpaceCreateDeviceRGB(),
                                          bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
            context.draw(source, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drawn else { return image }
        let box = pixels.withUnsafeBufferPointer { find($0, width: width, height: height, tolerance: tolerance) }
        if box == Box(left: 0, top: 0, right: width, bottom: height) { return image }
        guard let cut = source.cropping(to: CGRect(x: box.left, y: box.top, width: box.right - box.left,
                                                   height: box.bottom - box.top)) else { return image }
        return UIImage(cgImage: cut, scale: image.scale, orientation: .up)
    }

    /// Dónde está el dibujo. Primero las franjas de afuera (todo lo que haga falta) y después,
    /// como mucho un 6 % de cada lado, el margen de otro color que quede.
    private static func find(_ px: UnsafeBufferPointer<UInt8>, width: Int, height: Int, tolerance: Int) -> Box {
        let full = Box(left: 0, top: 0, right: width, bottom: height)
        var box = full

        /// Una fila o columna es lisa si casi todos sus puntos (98,5 %) son del color de la primera de ese lado.
        func flat(_ start: Int, _ step: Int, _ count: Int, _ color: Int) -> Bool {
            let allowed = count * 15 / 1000
            var different = 0
            var i = start * 4
            for _ in 0..<count {
                if abs(Int(px[i]) - Int(px[color])) > tolerance || abs(Int(px[i + 1]) - Int(px[color + 1])) > tolerance
                    || abs(Int(px[i + 2]) - Int(px[color + 2])) > tolerance {
                    different += 1
                    if different > allowed { return false }
                }
                i += step * 4
            }
            return true
        }

        for pass in 0..<3 {
            let before = box
            let limitY = pass == 0 ? height : (box.bottom - box.top) * 6 / 100
            let limitX = pass == 0 ? width : (box.right - box.left) * 6 / 100
            // Filas de arriba y de abajo.
            let wide = box.right - box.left
            var color = (box.top * width + box.left) * 4
            var n = 0
            while n < limitY, box.top < box.bottom, flat(box.top * width + box.left, 1, wide, color) { box.top += 1; n += 1 }
            if box.top >= box.bottom { return full }   // toda lisa: no hay dibujo
            color = ((box.bottom - 1) * width + box.left) * 4
            n = 0
            while n < limitY, box.bottom > box.top, flat((box.bottom - 1) * width + box.left, 1, wide, color) { box.bottom -= 1; n += 1 }
            // Columnas de la izquierda y de la derecha (solo a la altura del dibujo).
            let tall = box.bottom - box.top
            color = (box.top * width + box.left) * 4
            n = 0
            while n < limitX, box.left < box.right, flat(box.top * width + box.left, width, tall, color) { box.left += 1; n += 1 }
            color = (box.top * width + box.right - 1) * 4
            n = 0
            while n < limitX, box.right > box.left, flat(box.top * width + box.right - 1, width, tall, color) { box.right -= 1; n += 1 }
            // El borde del dibujo queda mezclado con el fondo: dos puntos más de cada lado recortado.
            if box.top > before.top { box.top += 2 }
            if box.bottom < before.bottom { box.bottom -= 2 }
            if box.left > before.left { box.left += 2 }
            if box.right < before.right { box.right -= 2 }
            // Si queda muy poco, mejor la foto entera.
            if box.right - box.left < width / 8 || box.bottom - box.top < height / 12 { return full }
            if box == before { break }
        }
        return box
    }
}
