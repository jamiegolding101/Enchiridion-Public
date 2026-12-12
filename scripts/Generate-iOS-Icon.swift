// Build the existing Android book and star mark as an opaque iPhone app
// icon. iOS supplies the outer mask, so the background fills the square.
import Foundation
import CoreGraphics
import ImageIO
import UniformTypeIdentifiers

let catalog = URL(fileURLWithPath: CommandLine.arguments[1], isDirectory: true)
let iconSet = catalog.appendingPathComponent("AppIcon.appiconset", isDirectory: true)
try FileManager.default.createDirectory(at: iconSet, withIntermediateDirectories: true)
let dimension = 1024
let space = CGColorSpace(name: CGColorSpace.sRGB)!
let canvas = CGContext(data: nil, width: dimension, height: dimension, bitsPerComponent: 8,
                       bytesPerRow: dimension * 4, space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
func color(_ rgb: Int) -> CGColor {
    CGColor(colorSpace: space, components: [CGFloat((rgb >> 16) & 255) / 255, CGFloat((rgb >> 8) & 255) / 255,
                                          CGFloat(rgb & 255) / 255, 1])!
}
func move(_ x: CGFloat, _ y: CGFloat) { canvas.move(to: CGPoint(x: x, y: y)) }
func line(_ x: CGFloat, _ y: CGFloat) { canvas.addLine(to: CGPoint(x: x, y: y)) }
func quad(_ a: CGFloat, _ b: CGFloat, _ x: CGFloat, _ y: CGFloat) {
    canvas.addQuadCurve(to: CGPoint(x: x, y: y), control: CGPoint(x: a, y: b))
}
let green = color(0x173E33)
canvas.setFillColor(green)
canvas.fill(CGRect(x: 0, y: 0, width: 1024, height: 1024))
canvas.translateBy(x: 512, y: 512)
canvas.scaleBy(x: 11.4, y: -11.4)
canvas.translateBy(x: -54, y: -50)
canvas.setFillColor(color(0xEAF1DF))
move(26,39)
quad(42,36,54,47)
quad(66,36,82,39)
line(82,70)
quad(67,68,54,80)
quad(41,68,26,70)
canvas.closePath()
canvas.fillPath()
canvas.setStrokeColor(green)
canvas.setLineWidth(3.25)
canvas.setLineCap(.round)
move(54,49)
line(54,77)
move(33,54)
quad(41,54,47,58)
move(33,61)
quad(41,61,47,65)
move(61,58)
quad(67,54,75,54)
move(61,65)
quad(67,61,75,61)
canvas.strokePath()
canvas.setFillColor(color(0xE8BB74))
move(54,18)
line(57,26)
line(65,29)
line(57,32)
line(54,40)
line(51,32)
line(43,29)
line(51,26)
canvas.closePath()
canvas.fillPath()

let file = iconSet.appendingPathComponent("Enchiridion.png")
let destination = CGImageDestinationCreateWithURL(file as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(destination, canvas.makeImage()!, nil)
precondition(CGImageDestinationFinalize(destination))
let source = CGImageSourceCreateWithURL(file as CFURL, nil)!
let result = CGImageSourceCreateImageAtIndex(source, 0, nil)!
precondition(result.width == dimension && result.height == dimension)
precondition([CGImageAlphaInfo.none, .noneSkipLast, .noneSkipFirst].contains(result.alphaInfo))
let info = #"{"info":{"version":1,"author":"xcode"}}"#
let contents = #"{"images":[{"filename":"Enchiridion.png","idiom":"universal","platform":"ios","size":"1024x1024"}],"info":{"version":1,"author":"xcode"}}"#
try info.write(to: catalog.appendingPathComponent("Contents.json"), atomically: true, encoding: .utf8)
try contents.write(to: iconSet.appendingPathComponent("Contents.json"), atomically: true, encoding: .utf8)
print("PASS opaque 1024 x 1024 app icon")
