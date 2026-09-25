import SwiftUI
import UniformTypeIdentifiers

/// Standalone Advertisements screen. Also embeddable as a subsection
/// (`showRotationToggle: true`, no navigation chrome) inside Overlay
/// Settings — see AC4.6. Both call sites share ONE `AdvertisementsViewModel`
/// instance (injected via `.environmentObject`), so an ad added on either
/// screen is immediately visible on the other.
struct AdvertisementsView: View {
    @ObservedObject var viewModel: AdvertisementsViewModel
    /// True when embedded inside Overlay Settings with ad-rotation on —
    /// shows the per-ad "Include in rotation" checkbox. The standalone
    /// screen passes `false` (matches Android: the standalone screen never
    /// shows this checkbox, only the rotation-aware Overlay Settings one does).
    var showRotationToggle: Bool = false
    /// Wraps content in a `List`/navigation title when true (standalone
    /// use); false when embedded as a subsection of another scrollable
    /// screen (Overlay Settings).
    var isStandaloneScreen: Bool = true

    @State private var isImporterPresented = false
    @State private var newAdName = ""
    @State private var newAdImageUrl = ""

    var body: some View {
        Group {
            if isStandaloneScreen {
                List { content }
                    .navigationTitle("Advertisements")
                    .toolbar { addToolbar }
            } else {
                VStack(alignment: .leading, spacing: 12) { content }
            }
        }
        .fileImporter(isPresented: $isImporterPresented, allowedContentTypes: [.image, .pdf], allowsMultipleSelection: true) { result in
            if case .success(let urls) = result {
                viewModel.importFiles(urls)
            }
        }
        .alert("Error", isPresented: .constant(viewModel.errorMessage != nil), presenting: viewModel.errorMessage) { _ in
            Button("OK") { viewModel.errorMessage = nil }
        } message: { message in
            Text(message)
        }
    }

    @ViewBuilder
    private var content: some View {
        if !isStandaloneScreen {
            HStack {
                Text("Advertisements").font(.headline)
                Spacer()
                Button("Add") { isImporterPresented = true }
            }
        }

        addFromUrlSection

        if viewModel.ads.isEmpty {
            Text("No advertisements. Import images or PDF files.")
                .foregroundStyle(.secondary)
        } else {
            ForEach(viewModel.ads, id: \.id) { ad in
                adRow(ad)
            }
            if isStandaloneScreen {
                Button("Clear All", role: .destructive) { viewModel.clearAll() }
            }
        }
    }

    private var addFromUrlSection: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Add from URL").font(.subheadline).foregroundStyle(.secondary)
            TextField("Name", text: $newAdName).textFieldStyle(.roundedBorder)
            TextField("Image URL", text: $newAdImageUrl).textFieldStyle(.roundedBorder).autocorrectionDisabled()
            Button("Add") {
                viewModel.addFromUrl(name: newAdName, imageUrlString: newAdImageUrl)
                newAdName = ""
                newAdImageUrl = ""
            }
            .disabled(newAdName.isEmpty || newAdImageUrl.isEmpty)
        }
    }

    private var addToolbar: some ToolbarContent {
        ToolbarItem(placement: .primaryAction) {
            Button("Add", systemImage: "plus") { isImporterPresented = true }
        }
    }

    @ViewBuilder
    private func adRow(_ ad: Advertisement) -> some View {
        HStack(spacing: 12) {
            adThumbnail(ad)
            VStack(alignment: .leading) {
                Text(ad.name)
                Text(ad.mediaType == .pdfPage ? "PDF page \(ad.pageIndex + 1)" : "Image")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            if showRotationToggle {
                Toggle("", isOn: Binding(
                    get: { ad.includeInRotation },
                    set: { viewModel.setIncludeInRotation(ad.id, $0) }
                ))
                .labelsHidden()
            }
            Button(role: .destructive) { viewModel.delete(ad.id) } label: {
                Image(systemName: "trash")
            }
        }
    }

    @ViewBuilder
    private func adThumbnail(_ ad: Advertisement) -> some View {
        switch ad.mediaType {
        case .image:
            if let uiImage = UIImage(contentsOfFile: ad.sourceUri) {
                Image(uiImage: uiImage).resizable().scaledToFill().frame(width: 44, height: 44).clipped().cornerRadius(4)
            } else {
                placeholderThumbnail(systemName: "photo")
            }
        case .pdfPage:
            placeholderThumbnail(systemName: "doc.richtext")
        }
    }

    private func placeholderThumbnail(systemName: String) -> some View {
        Image(systemName: systemName)
            .frame(width: 44, height: 44)
            .background(Color.gray.opacity(0.2))
            .cornerRadius(4)
    }
}
