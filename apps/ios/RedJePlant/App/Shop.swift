import RJPCore
import StoreKit

/// Paying for sync through the App Store (apps/ios/README.md, "Paying through Apple"). A purchase belongs to a garden: Apple
/// only gets its `billing_ref`, a random number, and the server checks what Apple signed.
@Observable
final class Shop {
    static let productId = "nl.redjeplant.app.sync.monthly"

    enum Offer {
        case loading
        /// The App Store has nothing for sale, or our server can't take it yet. Then nobody can pay.
        case notForSale
        case failed
        case ready(Product)
    }

    /// What the user has to know or choose.
    enum Notice: Hashable {
        /// Apple waits for the payment, or for a parent to approve it.
        case pending
        /// Paid, but our server did not confirm it yet.
        case notConfirmed
        /// This Apple account pays for another garden.
        case otherGarden
        /// The garden is paid for already, in another way.
        case paidElsewhere
        case failed
    }

    private(set) var offer = Offer.loading
    private(set) var notice: Notice?
    private(set) var busy = false
    /// The purchase that pays for this garden, to ask the money back.
    private(set) var purchase: Transaction.ID?

    @ObservationIgnored private let sync: SyncState
    @ObservationIgnored private var updates: Task<Void, Never>?

    init(sync: SyncState) { self.sync = sync }

    /// Purchases that end outside the app: approved by a parent, or on another phone. Apple wants an app to listen from its start.
    func listen() {
        guard updates == nil else { return }
        updates = Task { [weak self] in
            for await result in Transaction.updates { await self?.hand(in: result) }
        }
    }

    /// What is for sale, and whether this Apple account pays already.
    func load() async {
        guard let api = sync.api else { return }
        notice = nil
        do {
            let ready = try await api.json("GET", "billing/apple")["ready"]?.bool == true
            guard ready, let product = try await Product.products(for: [Self.productId]).first else {
                offer = .notForSale
                return
            }
            offer = .ready(product)
        } catch let error as SyncError {
            offer = error == .offline ? .failed : .notForSale
        } catch {
            offer = .failed
        }
        if sync.garden?.subscription.state != .active || sync.garden?.subscription.provider == .apple { await look() }
    }

    /// Looks for a purchase of this Apple account that still counts.
    private func look() async {
        for await result in Transaction.currentEntitlements { await hand(in: result) }
    }

    func buy(_ product: Product) async {
        guard !busy, let ref = sync.garden?.billingRef, let account = UUID(uuidString: ref) else { return }
        (busy, notice) = (true, nil)
        defer { busy = false }
        do {
            switch try await product.purchase(options: [.appAccountToken(account)]) {
            case .success(let result): await hand(in: result)
            case .pending: notice = .pending
            case .userCancelled: break
            @unknown default: break
            }
        } catch {
            notice = .failed
        }
    }

    /// "Restore purchases": asks Apple again, with the password of the account.
    func restore() async {
        guard !busy else { return }
        (busy, notice) = (true, nil)
        defer { busy = false }
        do {
            try await AppStore.sync()
            await look()
        } catch StoreKitError.userCancelled {
        } catch {
            notice = .failed
        }
    }

    /// The user chose to use the subscription of this Apple account here instead.
    func move() async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        for await result in Transaction.currentEntitlements { await hand(in: result, move: true) }
    }

    /// Gives a purchase to the server. It is finished only when the server has it; until then Apple offers it again at every start.
    private func hand(in result: VerificationResult<Transaction>, move: Bool = false) async {
        guard case .verified(let transaction) = result, transaction.productID == Self.productId, let api = sync.api else { return }
        // Over already: the server learns that from Apple.
        if transaction.revocationDate != nil || transaction.expirationDate.map({ $0 < .now }) ?? false { return await transaction.finish() }
        do {
            let answer = try await api.json("POST", "billing/apple", .object(["transaction": .string(result.jwsRepresentation), "move": .bool(move)]))
            guard let subscription = Subscription(json: answer["subscription"]) else { throw SyncError.offline }
            await transaction.finish()
            (purchase, notice) = (transaction.id, nil)
            sync.paid(subscription)
        } catch let error as SyncError {
            notice = switch error.code {
            case "other_garden": .otherGarden
            case "has_subscription": .paidElsewhere
            default: .notConfirmed
            }
        } catch {
            notice = .notConfirmed
        }
    }
}
