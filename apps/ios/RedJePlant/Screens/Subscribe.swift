import RJPCore
import StoreKit
import SwiftUI

/// Paying for sync, and everything after. Someone can also have paid on the site or on an Android phone.
struct Subscribe: View {
    let subscription: RJPCore.Subscription
    @Environment(AppModel.self) private var app
    @State private var managing = false
    @State private var refunding = false

    private var shop: Shop { app.shop }

    /// Nobody pays yet, or what they paid for ends by itself.
    private var offering: Bool {
        subscription.state == .none || (subscription.provider == .gift && !subscription.renews) || (subscription.state == .lapsed && !subscription.renews)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if offering { offer } else { running }
            if let notice = shop.notice { words(notice) }
        }
        .task(id: subscription) { await shop.load() }
        .manageSubscriptionsSheet(isPresented: $managing)
        .refundRequestSheet(for: shop.purchase ?? 0, isPresented: $refunding)
    }

    @ViewBuilder private var offer: some View {
        if subscription.state == .active { Text(t("pay_gift", dateText(subscription.until))) }
        if subscription.state == .lapsed { Text(t("pay_lapsed", dateText(subscription.until), dateText(subscription.keptUntil))) }
        switch shop.offer {
        case .loading: Text(t("sync_looking")).announced()
        case .notForSale: Text(t("pay_error_not_configured"))
        case .failed:
            Text(t("pay_error_failed"))
            Button(t("pay_try_again")) { Task { await shop.load() } }.buttonStyle(.line)
        case .ready(let product):
            Text(t("subscribe_offer", product.displayPrice))
            Button(t("pay_subscribe", product.displayPrice)) { Task { await shop.buy(product) } }.buttonStyle(.mainWide).disabled(shop.busy).accessibilityIdentifier("pay")
            Text(t("subscribe_apple_terms")).type(.bodySmall).foregroundStyle(Rjp.muted)
            VStack(alignment: .leading, spacing: 0) {
                WebLink(text: t("sync_costs"), url: URL(string: "https://redjeplant.nl/costs"))
                WebLink(text: t("settings_privacy"), url: URL(string: "https://redjeplant.nl/privacy.html"))
                WebLink(text: t("subscribe_apple_eula"), url: URL(string: "https://www.apple.com/legal/internet-services/itunes/dev/stdeula/"))
                Button(t("subscribe_restore")) { Task { await shop.restore() } }.buttonStyle(.link).disabled(shop.busy)
            }
        }
    }

    @ViewBuilder private var running: some View {
        if subscription.state == .lapsed { Text(t("pay_late", dateText(subscription.keptUntil))) } else {
            Text(subscription.renews ? t("pay_running_plain") : t("pay_ending", dateText(subscription.until)))
        }
        switch subscription.provider {
        case .apple:
            Text(t("pay_apple"))
            Button(t("pay_manage")) { managing = true }.buttonStyle(.line)
            if shop.purchase != nil { Button(t("pay_withdraw")) { refunding = true }.buttonStyle(.link) }
        case .google: Text(t("pay_google"))
        case .stripe: WebLink(text: t("pay_manage"), url: URL(string: "https://redjeplant.nl/sync"))
        case .gift, nil: EmptyView()
        }
    }

    @ViewBuilder private func words(_ notice: Shop.Notice) -> some View {
        Text(notice.text).announced()
        switch notice {
        case .otherGarden: Button(t("subscribe_move")) { Task { await shop.move() } }.buttonStyle(.line).disabled(shop.busy)
        case .notConfirmed: Button(t("pay_check_again")) { Task { await shop.load() } }.buttonStyle(.line)
        case .paidElsewhere: Button(t("pay_manage")) { managing = true }.buttonStyle(.line)
        case .pending, .failed: EmptyView()
        }
    }
}

private extension Shop.Notice {
    var text: String {
        switch self {
        case .pending: t("subscribe_apple_pending")
        case .notConfirmed: t("subscribe_not_confirmed")
        case .otherGarden: t("subscribe_apple_elsewhere")
        case .paidElsewhere: t("subscribe_apple_twice")
        case .failed: t("pay_error_failed")
        }
    }
}
