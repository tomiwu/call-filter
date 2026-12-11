// cfaudio: read and set the macOS default INPUT device, and play a WAV into BlackHole output only.
// Build: swiftc -O cfaudio.swift -o .build/cfaudio   (macOS 12 or newer)
// Usage:
//   cfaudio list                      one line per input device: UID <TAB> name
//   cfaudio get                       UID of the default input device
//   cfaudio set <UID>                 make that input device the default input
//   cfaudio play-blackhole FILE [VOL] play FILE to the BlackHole output (0.0–1.0); refuse any other output
// list | get | set touch the default input only. play-blackhole routes playback to BlackHole and checks the route.
// Exit codes: 0 ok, 1 device not found or CoreAudio error, 2 bad usage.
import AVFoundation
import AudioToolbox
import CoreAudio
import Foundation

let system = AudioObjectID(kAudioObjectSystemObject)
let blackHoleName = ProcessInfo.processInfo.environment["BLACKHOLE_NAME"] ?? "BlackHole 2ch"

func address(_ selector: AudioObjectPropertySelector, scope: AudioObjectPropertyScope = kAudioObjectPropertyScopeGlobal)
    -> AudioObjectPropertyAddress
{
    AudioObjectPropertyAddress(mSelector: selector, mScope: scope, mElement: kAudioObjectPropertyElementMain)
}

func allDevices() -> [AudioDeviceID] {
    var addr = address(kAudioHardwarePropertyDevices)
    var size: UInt32 = 0
    guard AudioObjectGetPropertyDataSize(system, &addr, 0, nil, &size) == noErr else { return [] }
    var ids = [AudioDeviceID](repeating: 0, count: Int(size) / MemoryLayout<AudioDeviceID>.size)
    guard AudioObjectGetPropertyData(system, &addr, 0, nil, &size, &ids) == noErr else { return [] }
    return ids
}

func stringProperty(_ id: AudioObjectID, _ selector: AudioObjectPropertySelector) -> String? {
    var addr = address(selector)
    var value: Unmanaged<CFString>?
    var size = UInt32(MemoryLayout<Unmanaged<CFString>?>.size)
    guard AudioObjectGetPropertyData(id, &addr, 0, nil, &size, &value) == noErr, let text = value else { return nil }
    return text.takeRetainedValue() as String
}

func streamChannels(_ id: AudioObjectID, scope: AudioObjectPropertyScope) -> Int {
    var addr = address(kAudioDevicePropertyStreamConfiguration, scope: scope)
    var size: UInt32 = 0
    guard AudioObjectGetPropertyDataSize(id, &addr, 0, nil, &size) == noErr, size > 0 else { return 0 }
    let raw = UnsafeMutableRawPointer.allocate(byteCount: Int(size), alignment: MemoryLayout<AudioBufferList>.alignment)
    defer { raw.deallocate() }
    guard AudioObjectGetPropertyData(id, &addr, 0, nil, &size, raw) == noErr else { return 0 }
    let list = UnsafeMutableAudioBufferListPointer(raw.assumingMemoryBound(to: AudioBufferList.self))
    return list.reduce(0) { $0 + Int($1.mNumberChannels) }
}

func inputChannels(_ id: AudioObjectID) -> Int { streamChannels(id, scope: kAudioObjectPropertyScopeInput) }

func outputChannels(_ id: AudioObjectID) -> Int { streamChannels(id, scope: kAudioObjectPropertyScopeOutput) }

func inputDevices() -> [(uid: String, name: String, id: AudioDeviceID)] {
    allDevices().compactMap { id in
        guard inputChannels(id) > 0,
              let uid = stringProperty(id, kAudioDevicePropertyDeviceUID),
              let name = stringProperty(id, kAudioObjectPropertyName)
        else { return nil }
        return (uid, name, id)
    }
}

func outputDevices() -> [(uid: String, name: String, id: AudioDeviceID)] {
    allDevices().compactMap { id in
        guard outputChannels(id) > 0,
              let uid = stringProperty(id, kAudioDevicePropertyDeviceUID),
              let name = stringProperty(id, kAudioObjectPropertyName)
        else { return nil }
        return (uid, name, id)
    }
}

func blackHoleOutput() -> AudioDeviceID? {
    outputDevices().first(where: { $0.name == blackHoleName })?.id
}

func defaultInput() -> AudioDeviceID? {
    var addr = address(kAudioHardwarePropertyDefaultInputDevice)
    var id = AudioDeviceID(0)
    var size = UInt32(MemoryLayout<AudioDeviceID>.size)
    guard AudioObjectGetPropertyData(system, &addr, 0, nil, &size, &id) == noErr, id != 0 else { return nil }
    return id
}

func setDefaultInput(_ device: AudioDeviceID) -> Bool {
    var addr = address(kAudioHardwarePropertyDefaultInputDevice)
    var id = device
    return AudioObjectSetPropertyData(system, &addr, 0, nil, UInt32(MemoryLayout<AudioDeviceID>.size), &id) == noErr
}

func outputDevice(of unit: AudioUnit) -> AudioDeviceID? {
    var id = AudioDeviceID(0)
    var size = UInt32(MemoryLayout<AudioDeviceID>.size)
    guard
        AudioUnitGetProperty(
            unit, kAudioOutputUnitProperty_CurrentDevice, kAudioUnitScope_Global, 0, &id, &size) == noErr
    else { return nil }
    return id
}

func setOutputDevice(_ device: AudioDeviceID, on unit: AudioUnit) -> Bool {
    var id = device
    return AudioUnitSetProperty(
        unit, kAudioOutputUnitProperty_CurrentDevice, kAudioUnitScope_Global, 0, &id,
        UInt32(MemoryLayout<AudioDeviceID>.size)) == noErr
}

func playBlackHole(path: String, volume: Float?) {
    guard let hole = blackHoleOutput() else { fail("output device '\(blackHoleName)' not found") }
    guard FileManager.default.fileExists(atPath: path) else { fail("file not found: \(path)") }
    let url = URL(fileURLWithPath: path)
    let file: AVAudioFile
    do { file = try AVAudioFile(forReading: url) } catch { fail("cannot read WAV: \(error.localizedDescription)") }

    let engine = AVAudioEngine()
    let player = AVAudioPlayerNode()
    engine.attach(player)
    engine.connect(player, to: engine.mainMixerNode, format: file.processingFormat)
    guard let unit = engine.outputNode.audioUnit else { fail("no output audio unit") }
    if !setOutputDevice(hole, on: unit) { fail("cannot route output to '\(blackHoleName)'") }
    guard outputDevice(of: unit) == hole else {
        fail("refusing to play: output is not '\(blackHoleName)'")
    }
    if let volume { engine.mainMixerNode.outputVolume = max(0, min(1, volume)) }

    let done = DispatchSemaphore(value: 0)
    player.scheduleFile(file, at: nil) { done.signal() }
    do { try engine.start() } catch { fail("cannot start playback: \(error.localizedDescription)") }
    player.play()
    done.wait()
    player.stop()
    engine.stop()
    guard outputDevice(of: unit) == hole else {
        fail("refusing to play: output changed away from '\(blackHoleName)'")
    }
}

func fail(_ message: String, code: Int32 = 1) -> Never {
    FileHandle.standardError.write(Data("cfaudio: \(message)\n".utf8))
    exit(code)
}

let args = Array(CommandLine.arguments.dropFirst())
switch args.first {
case "list" where args.count == 1:
    for device in inputDevices() { print("\(device.uid)\t\(device.name)") }
case "get" where args.count == 1:
    guard let id = defaultInput(), let uid = stringProperty(id, kAudioDevicePropertyDeviceUID) else {
        fail("no default input device")
    }
    print(uid)
case "set" where args.count == 2:
    guard let device = inputDevices().first(where: { $0.uid == args[1] }) else {
        fail("no input device with UID \(args[1])")
    }
    if !setDefaultInput(device.id) { fail("CoreAudio refused to set the default input") }
case "play-blackhole" where args.count == 2:
    playBlackHole(path: args[1], volume: nil)
case "play-blackhole" where args.count == 3:
    guard let volume = Float(args[2]) else { fail("volume must be a number", code: 2) }
    playBlackHole(path: args[1], volume: volume)
default:
    fail(
        "usage: cfaudio list | get | set <UID> | play-blackhole FILE [VOLUME]",
        code: 2)
}