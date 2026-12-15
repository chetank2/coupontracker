// Local macOS Vision adapter for the host detector benchmark.
import Foundation
import Vision

struct LineEvidence: Encodable {
    let bounds: [Double]
    let terms: [UInt32]
}

func hash(_ token: String) -> UInt32 {
    token.utf8.reduce(2_166_136_261) { ($0 ^ UInt32($1)) &* 16_777_619 }
}

let matcher = try NSRegularExpression(pattern: #"[\p{L}]+|[\p{N}]+|[^\s]"#)

func terms(_ text: String) -> [UInt32] {
    let value = text.lowercased() as NSString
    let range = NSRange(location: 0, length: value.length)
    var result: [UInt32] = []
    for match in matcher.matches(in: value as String, range: range) {
        let token = value.substring(with: match.range)
        if token.allSatisfy({ $0.isNumber }) {
            result.append(hash("number"))
            continue
        }
        result.append(hash("word:" + token))
        if token.count >= 3 && token.allSatisfy({ $0.isLetter }) {
            let characters = Array(token)
            for index in 0...(characters.count - 3) {
                result.append(hash("tri:" + String(characters[index..<(index + 3)])))
            }
        }
    }
    return result
}

let input = FileHandle.standardInput.readDataToEndOfFile()
let paths = try JSONDecoder().decode([String].self, from: input)
var evidence: [String: [LineEvidence]] = [:]
for path in paths {
    let request = VNRecognizeTextRequest()
    request.recognitionLevel = .fast
    request.usesLanguageCorrection = false
    request.recognitionLanguages = ["en-US"]
    try VNImageRequestHandler(url: URL(fileURLWithPath: path)).perform([request])
    evidence[path] = (request.results ?? []).compactMap { observation in
        guard let text = observation.topCandidates(1).first?.string else { return nil }
        let box = observation.boundingBox
        return LineEvidence(bounds: [box.minX, 1 - box.maxY, box.maxX, 1 - box.minY],
                            terms: terms(text))
    }
}
FileHandle.standardOutput.write(try JSONEncoder().encode(evidence))
