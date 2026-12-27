import Shared
import SwiftUI

extension Color {
    init(rgb: Int) {
        self.init(
            red: Double((rgb >> 16) & 255) / 255,
            green: Double((rgb >> 8) & 255) / 255,
            blue: Double(rgb & 255) / 255
        )
    }
}

enum Palette {
    static let felt = Color(rgb: 0x302E2B)
    static let panel = Color(rgb: 0x262522)
    static let green = Color(rgb: 0x81B64C)
    static let bad = Color(rgb: 0xE0483A)
    static let yellow = Color(rgb: 0xE8B13C)

    static func color(_ tone: Tone) -> Color {
        switch tone {
        case .good, .adjust: green
        case .bad: bad
        case .warn: yellow
        case .teach: Color(rgb: 0x36BBC6)
        default: .secondary
        }
    }
}

struct BoardTheme {
    let name: String
    let light: Int
    let dark: Int
    let lightHighlight: Int
    let darkHighlight: Int

    static let all = [
        BoardTheme(name: "Green", light: 0xEBECD0, dark: 0x739552, lightHighlight: 0xF5F682, darkHighlight: 0xB9CA43),
        BoardTheme(name: "Walnut", light: 0xF0D9B5, dark: 0xB58863, lightHighlight: 0xF6EB72, darkHighlight: 0xDCC34B),
        BoardTheme(name: "Slate", light: 0xDEE3E6, dark: 0x7D95A6, lightHighlight: 0xE6EDA0, darkHighlight: 0xA9BD6F)
    ]

    func color(light isLight: Bool, highlighted: Bool) -> Color {
        if highlighted { return Color(rgb: isLight ? lightHighlight : darkHighlight) }
        return Color(rgb: isLight ? light : dark)
    }
}

struct BoardView: View {
    let position: Position
    let theme: BoardTheme
    let flipped: Bool
    var last: String?
    var arrows: [Arrow] = []
    var mark: Mark?
    var move: ((String) -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var selected: Int?
    @State private var drag: HeldPiece?
    @State private var pieces: [Piece] = []
    @State private var promotion: [String] = []

    private struct Piece: Identifiable {
        let id: UUID
        let symbol: Character
        let square: Int
    }

    private struct HeldPiece {
        let square: Int
        let location: CGPoint
    }

    private var board: String { IosBridgeKt.boardText(position: position) }

    var body: some View {
        GeometryReader { geometry in
            boardSurface(cell: geometry.size.width / 8)
        }
        .aspectRatio(1, contentMode: .fit)
        .onChange(of: board, initial: true) { before, after in
            updatePieces(before: before, after: after)
            selected = nil
            drag = nil
        }
        .onChange(of: move != nil) { _, enabled in
            if !enabled {
                selected = nil
                drag = nil
            }
        }
        .confirmationDialog("Promote pawn", isPresented: Binding(
            get: { !promotion.isEmpty },
            set: { if !$0 { promotion = [] } }
        )) {
            ForEach(promotion, id: \.self) { choice in
                Button(Self.pieceLabel(Character(String(choice.suffix(1))), includeSide: false)) {
                    move?(choice)
                    promotion = []
                }
            }
        }
    }

    private func boardSurface(cell: CGFloat) -> some View {
        let legal: [String] = move == nil ? [] : position.legalMoves()
        let starts = Set(legal.map { Self.square($0, at: 0) })
        return ZStack(alignment: .topLeading) {
            squares(cell: cell, starts: starts, legal: legal)
            pieceLayer(cell: cell)
            Canvas { context, _ in
                for arrow in arrows { draw(arrow, in: context, cell: cell) }
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .zIndex(2)
            if let mark { badge(mark, cell: cell) }
        }
        .contentShape(Rectangle())
        .gesture(dragGesture(cell: cell, starts: starts, legal: legal), including: move == nil ? .none : .all)
        .simultaneousGesture(
            SpatialTapGesture().onEnded { value in
                if let target = square(at: value.location, cell: cell) {
                    tap(target, starts: starts, legal: legal)
                }
            },
            including: move == nil ? .none : .all
        )
    }

    private func squares(cell: CGFloat, starts: Set<Int>, legal: [String]) -> some View {
        let symbols = Array(board)
        let destinations: Set<Int> = selected.map { from in
            Set(legal.filter { Self.square($0, at: 0) == from }.map { Self.square($0, at: 2) })
        } ?? []
        let previous = last.map { [Self.square($0, at: 0), Self.square($0, at: 2)] } ?? []
        return ForEach(0..<64) { square in
            let light = (square % 8 + square / 8) % 2 == 1
            let display = flipped ? 63 - square : square
            let notation = Self.notation(square)
            let color = theme.color(light: light, highlighted: selected == square || previous.contains(square))
            Rectangle().fill(color)
                .overlay(alignment: .bottomTrailing) {
                    if display / 8 == 0 { coordinate(String(notation.prefix(1)), light: light, cell: cell) }
                }
                .overlay(alignment: .topLeading) {
                    if display % 8 == 0 { coordinate(String(notation.suffix(1)), light: light, cell: cell) }
                }
                .overlay {
                    if destinations.contains(square) {
                        Circle().fill(.black.opacity(0.22)).frame(width: cell * 0.24)
                    }
                }
                .frame(width: cell, height: cell)
                .position(center(square, cell: cell))
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(notation), \(Self.pieceLabel(symbols[square]))")
                .accessibilityAddTraits(move == nil ? [] : .isButton)
                .accessibilityAction { tap(square, starts: starts, legal: legal) }
        }
    }

    private func pieceLayer(cell: CGFloat) -> some View {
        ForEach(pieces) { piece in
            let held = drag?.square == piece.square ? drag : nil
            let point = held.map { CGPoint(x: $0.location.x, y: $0.location.y - cell * 0.18) }
                ?? center(piece.square, cell: cell)
            PieceImages.image(piece.symbol)
                .resizable().scaledToFit()
                .frame(width: cell * 0.94, height: cell * 0.94)
                .scaleEffect(held == nil ? 1 : 1.25)
                .shadow(color: .black.opacity(held == nil ? 0 : 0.55), radius: cell * 0.10, y: 4)
                .position(point)
                .zIndex(held == nil ? 1 : 4)
                .accessibilityHidden(true)
        }
    }

    private func badge(_ mark: Mark, cell: CGFloat) -> some View {
        let point = center(Int(mark.square), cell: cell)
        let correct = mark.tone == .good || mark.tone == .adjust
        return Image(systemName: correct ? "checkmark.circle.fill" : "xmark.circle.fill")
            .font(.system(size: cell * 0.38, weight: .bold))
            .foregroundStyle(.white, Palette.color(mark.tone))
            .position(x: point.x + cell * 0.29, y: point.y - cell * 0.29)
            .accessibilityHidden(true)
            .zIndex(3)
    }

    private func dragGesture(cell: CGFloat, starts: Set<Int>, legal: [String]) -> some Gesture {
        DragGesture(minimumDistance: 5)
            .onChanged { value in
                guard let from = square(at: value.startLocation, cell: cell), starts.contains(from) else { return }
                if drag == nil { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
                selected = from
                drag = HeldPiece(square: from, location: value.location)
            }
            .onEnded { value in
                if let from = square(at: value.startLocation, cell: cell), let to = square(at: value.location, cell: cell) {
                    submit(from, to, legal: legal)
                }
                drag = nil
            }
    }

    private func updatePieces(before: String, after: String) {
        let slides = IosBridgeKt.boardSlides(before: before, after: after)
        let oldPieces = Dictionary(uniqueKeysWithValues: pieces.map { ($0.square, $0) })
        let layout = after.enumerated().compactMap { square, symbol -> Piece? in
            guard symbol != "." else { return nil }
            let origin = slides[KotlinInt(int: Int32(square))].map { Int($0.intValue) } ?? square
            let old = oldPieces[origin]
            return Piece(id: old?.symbol == symbol ? old?.id ?? UUID() : UUID(), symbol: symbol, square: square)
        }
        withAnimation(reduceMotion ? nil : .easeOut(duration: 0.20)) { pieces = layout }
    }

    private func coordinate(_ label: String, light: Bool, cell: CGFloat) -> some View {
        Text(label).font(.system(size: cell * 0.20, weight: .bold))
            .foregroundStyle(theme.color(light: !light, highlighted: false))
            .padding(2).accessibilityHidden(true)
    }

    private func center(_ square: Int, cell: CGFloat) -> CGPoint {
        let screen = flipped ? 63 - square : square
        return CGPoint(x: (CGFloat(screen % 8) + 0.5) * cell, y: (CGFloat(7 - screen / 8) + 0.5) * cell)
    }

    private func square(at point: CGPoint, cell: CGFloat) -> Int? {
        guard cell > 0, point.x >= 0, point.y >= 0, point.x < cell * 8, point.y < cell * 8 else { return nil }
        let square = (7 - Int(point.y / cell)) * 8 + Int(point.x / cell)
        return flipped ? 63 - square : square
    }

    static func square(_ move: String, at index: Int) -> Int {
        Int(Position.companion.sq(s: move, at: Int32(index)))
    }

    private static func notation(_ square: Int) -> String {
        "\(Array("abcdefgh")[square % 8])\(square / 8 + 1)"
    }

    private static func pieceLabel(_ symbol: Character, includeSide: Bool = true) -> String {
        let names: [String: String] = ["p": "pawn", "n": "knight", "b": "bishop", "r": "rook", "q": "queen", "k": "king"]
        guard let name = names[symbol.lowercased()] else { return "empty" }
        return includeSide ? "\(symbol.isUppercase ? "white" : "black") \(name)" : name.capitalized
    }

    private func tap(_ square: Int, starts: Set<Int>, legal: [String]) {
        if selected == square { selected = nil }
        else if starts.contains(square) {
            selected = square
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        } else if let selected { submit(selected, square, legal: legal) }
    }

    private func submit(_ from: Int, _ to: Int, legal: [String]) {
        let choices = legal.filter { Self.square($0, at: 0) == from && Self.square($0, at: 2) == to }
        if choices.count > 1 { promotion = choices }
        else if let choice = choices.first { move?(choice) }
    }

    private func draw(_ arrow: Arrow, in context: GraphicsContext, cell: CGFloat) {
        let start = center(Int(arrow.from), cell: cell)
        let end = center(Int(arrow.to), cell: cell)
        let length = hypot(end.x - start.x, end.y - start.y)
        guard length > 0 else { return }
        let dx = (end.x - start.x) / length
        let dy = (end.y - start.y) / length
        let neck = CGPoint(x: end.x - dx * cell * 0.31, y: end.y - dy * cell * 0.31)
        let color = Palette.color(arrow.tone).opacity(0.88)
        let shaft = Path { path in
            path.move(to: start)
            path.addLine(to: neck)
        }
        context.stroke(shaft, with: .color(color), style: StrokeStyle(lineWidth: cell * 0.14, lineCap: .round))
        let head = Path { path in
            path.move(to: end)
            path.addLine(to: CGPoint(x: neck.x - dy * cell * 0.17, y: neck.y + dx * cell * 0.17))
            path.addLine(to: CGPoint(x: neck.x + dy * cell * 0.17, y: neck.y - dx * cell * 0.17))
            path.closeSubpath()
        }
        context.fill(head, with: .color(color))
    }
}

/// The build copies loose PNGs into the bundle alongside the opening JSON and sounds.
enum PieceImages {
    private static let images: [Character: UIImage] = Dictionary(
        uniqueKeysWithValues: "PNBRQKpnbrqk".compactMap { piece in
            let name = "piece_\(piece.isUppercase ? "w" : "b")\(piece.lowercased())"
            guard let path = Bundle.main.path(forResource: name, ofType: "png"),
                  let image = UIImage(contentsOfFile: path) else { return nil }
            return (piece, image)
        }
    )

    static func image(_ piece: Character) -> Image {
        if let image = images[piece] { return Image(uiImage: image).renderingMode(.original) }
        return Image(systemName: "questionmark.square")
    }
}
