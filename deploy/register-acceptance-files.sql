USE data_db;

-- Known repository fixtures and verified synthetic imports in the shared workspace.
INSERT INTO acceptance_import_file (file_digest,description) VALUES
    (UNHEX('f36ed8a4d3e488b9b6cc63f6576c4201229a52d5581757c799d776bae1de1fdf'), 'aliases.csv'),
    (UNHEX('16c260dbb98260747168a89b98d5be9e358b9b60ebcedd4b04761815f4c0daf8'), 'aliases.xlsx'),
    (UNHEX('3159d47b250de44dc41b26eed1777c0b95faed0c156d5fa0354f604920ece0f1'), 'identity-basis.csv'),
    (UNHEX('101b8085c7a5d47fbe00ffbd0676fa4aecbde12c67d081e3a7832a421b6e2700'), 'invalid-100.csv'),
    (UNHEX('96abece612fcda34e024841e72deee1bf0dc24c222ee402c55b5f21e5c5cc02f'), 'invalid-100.xlsx'),
    (UNHEX('f267b4fd5c7a24112edc3da45804765da93621f820a299671afc23c449f5dce5'), 'privacy.csv'),
    (UNHEX('908036692dfdb20ea56374a75bbf505734b4cea716407c343cdc3bac2174f30e'), 'privacy.xlsx'),
    (UNHEX('e76e5d55947a521d4969ea5db19348665a397e00d6fd44e3ddef5ce467cbd0b7'), 'review-cases.csv'),
    (UNHEX('8f2673132dde5859eee5866cb218b661e759a5cfba67341585e542e164806cc7'), 'review-cases.xlsx'),
    (UNHEX('f03e3ad6fba7ab76a5557869497597278c05309f76ce5e2c39a0426d94641909'), 'standard.csv'),
    (UNHEX('ab3d47db12a1c471f1505b2837dac9598738493036e0e04ac6168e6908a4d7b2'), 'standard.xlsx'),
    (UNHEX('f5899d7837f2c6f521500dbd2d7bc5a668ac7ed0c52e3da2a51e749981c8d93c'), 'valid.csv'),
    (UNHEX('6c1acc8430ec5fd665272abd05cdbe7077acab555331c3c544b83e92d741891c'), 'valid.xlsx'),
    (UNHEX('157c33d36ccbbc6e83260eba776ed4341a0532e303bc08754fbccffb8d9fe8b8'), 'T171 合成流程验证'),
    (UNHEX('aa203e6b0786e7bda8ac230cd461a0b0da154609b80d753c372e46fae33e7264'), 'T174 无来源验收'),
    (UNHEX('bea00e766cf86f1d4f3e51efd47c59af7bbeea917063e3dfa98e03b7e53f2b8a'), 'T174 混合来源验收')
ON DUPLICATE KEY UPDATE description=acceptance_import_file.description;
