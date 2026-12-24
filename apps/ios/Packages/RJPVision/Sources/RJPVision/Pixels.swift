/// A photo as the models take it: red, green, blue and a fourth byte that is not used, row by row from the top.
public struct Pixels: Sendable {
    public let bytes: [UInt8]
    public let width: Int
    public let height: Int

    public init(bytes: [UInt8], width: Int, height: Int) {
        precondition(bytes.count == width * height * 4)
        (self.bytes, self.width, self.height) = (bytes, width, height)
    }
}
