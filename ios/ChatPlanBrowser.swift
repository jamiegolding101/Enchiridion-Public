import AuthenticationServices
import Network
import UIKit

// The provider redirects only to the local listener. No authorization code
// or token travels through a custom app link. All callbacks run on main.
@MainActor
final class ChatPlanBrowser: NSObject, ASWebAuthenticationPresentationContextProviding {
    private var listener: NWListener?
    private var browser: ASWebAuthenticationSession?
    private var attempt: ChatPlan.Attempt?
    private var timeout: Task<Void, Never>?
    private var pending: CheckedContinuation<ChatPlan.Authorization, Error>?
    private var connections = [ObjectIdentifier: NWConnection]()
    private let window: UIWindow
#if targetEnvironment(simulator)
    private var simulatedBrowser: NWConnection?
#endif

    init(window: UIWindow) { self.window = window }

    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor { window }

    func signIn(host: UUID, client: String?, hint: String?) async throws -> ChatPlan.Authorization {
        try Task.checkCancellation()
        let options = NWParameters.tcp
        options.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any)
        options.requiredInterfaceType = .loopback
        let listener = try NWListener(using: options)
        self.listener = listener
        return try await withTaskCancellationHandler(operation: {
            try await withCheckedThrowingContinuation { continuation in
                self.pending = continuation
                listener.stateUpdateHandler = { [weak self] state in
                    Task { @MainActor in
                        guard let self, self.pending != nil else { return }
                        switch state {
                        case .ready:
                            guard let port = self.listener?.port, self.attempt == nil else { return }
                            do {
                                let attempt = try ChatPlan.Attempt(host: host, port: port.rawValue, client: client, hint: hint)
                                self.attempt = attempt
                                self.open(attempt)
                            } catch { self.finish(.failure(error)) }
                        case .failed, .cancelled: self.finish(.failure(PlanError.invalid))
                        default: break
                        }
                    }
                }
                listener.newConnectionHandler = { [weak self] connection in
                    Task { @MainActor in
                        guard let self, self.pending != nil, self.connections.count < 5,
                              case .hostPort(let peer, _) = connection.endpoint,
                              case .ipv4(let ip) = peer, ip.rawValue == IPv4Address.loopback.rawValue else {
                            connection.cancel()
                            return
                        }
                        self.connections[ObjectIdentifier(connection)] = connection
                        connection.start(queue: .main)
                        self.receive(connection, Data())
                        DispatchQueue.main.asyncAfter(deadline: .now() + 5) { [weak self] in self?.close(connection) }
                    }
                }
                listener.start(queue: .main)
                self.timeout = Task { @MainActor [weak self] in
                    do { try await Task.sleep(nanoseconds: 300_000_000_000) } catch { return }
                    self?.finish(.failure(PlanError.expired))
                }
            }
        }, onCancel: { [weak self] in
            Task { @MainActor in self?.finish(.failure(CancellationError())) }
        })
    }

    private func open(_ attempt: ChatPlan.Attempt) {
#if targetEnvironment(simulator)
        if ChatPlanClient.testing {
            guard let port = listener?.port else { finish(.failure(PlanError.invalid)); return }
            let simulation = NWConnection(host: "127.0.0.1", port: port, using: .tcp)
            simulatedBrowser = simulation
            simulation.start(queue: .main)
            let path = "/auth/callback?state=\(attempt.state)&code=synthetic&client_id=oaiapp_simulated"
            let request = "GET \(path) HTTP/1.1\r\nHost: 127.0.0.1:\(port.rawValue)\r\n\r\n"
            simulation.send(content: Data(request.utf8), completion: .contentProcessed { [weak self] error in
                if error != nil { Task { @MainActor in self?.finish(.failure(PlanError.invalid)) } }
            })
            return
        }
#endif
        let session = ASWebAuthenticationSession(url: attempt.url, callbackURLScheme: nil) { [weak self] _, _ in
            Task { @MainActor in self?.finish(.failure(PlanError.declined)) }
        }
        session.presentationContextProvider = self
        browser = session
        if !session.start() { finish(.failure(PlanError.invalid)) }
    }

    private func close(_ connection: NWConnection) {
        connections.removeValue(forKey: ObjectIdentifier(connection))
        connection.cancel()
    }

    private func receive(_ connection: NWConnection, _ prefix: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 4096) { [weak self] bytes, _, ended, error in
            Task { @MainActor in
                guard let self, self.pending != nil, self.connections[ObjectIdentifier(connection)] != nil,
                      let bytes, error == nil, prefix.count + bytes.count <= 32768,
                      let port = self.listener?.port, let attempt = self.attempt else {
                    self?.close(connection)
                    return
                }
                let data = prefix + bytes
                guard let end = data.range(of: Data("\r\n\r\n".utf8)) else {
                    if ended { self.close(connection) } else { self.receive(connection, data) }
                    return
                }
                let lines = String(decoding: data[..<end.lowerBound], as: UTF8.self).components(separatedBy: "\r\n")
                let request = lines[0].split(separator: " ")
                let hosts = lines.dropFirst().filter { $0.lowercased().hasPrefix("host:") }
                guard request.count == 3, request[0] == "GET", request[1].hasPrefix("/auth/callback?"),
                      hosts.count == 1, hosts.first?.dropFirst(5).trimmingCharacters(in: .whitespaces) == "127.0.0.1:\(port.rawValue)" else {
                    self.close(connection)
                    return
                }
                do {
                    let result = try attempt.accept("http://127.0.0.1:\(port.rawValue)" + String(request[1]))
                    let response = "HTTP/1.1 204 No Content\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n"
                    connection.send(content: Data(response.utf8), completion: .contentProcessed { [weak self] _ in
                        Task { @MainActor in self?.finish(.success(result)) }
                    })
                } catch PlanError.declined { self.finish(.failure(PlanError.declined)) }
                catch { self.close(connection) }
            }
        }
    }

    private func finish(_ result: Result<ChatPlan.Authorization, Error>) {
        guard let continuation = pending else { return }
        pending = nil
        timeout?.cancel()
        timeout = nil
        listener?.cancel()
        listener = nil
        for connection in connections.values { connection.cancel() }
        connections.removeAll()
        browser?.cancel()
        browser = nil
#if targetEnvironment(simulator)
        simulatedBrowser?.cancel()
        simulatedBrowser = nil
#endif
        attempt = nil
        continuation.resume(with: result)
    }
}
