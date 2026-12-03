'use strict';

const path = require('path');

const logo = path.join(__dirname, '..', 'assets', 'logo_ict_textless.png');
const headerHeight = 76;

function addPdfLetterhead(pdf) {
  function drawHeader() {
    const {left, right} = pdf.page.margins;
    const top = pdf.page.margins.top;
    // A page can be added in the middle of PDFKit's continued text flow.
    const font = pdf._font;
    const fontSize = pdf._fontSize;
    const fillColor = pdf._fillColor;
    const wrapper = pdf._wrapper;
    const textOptions = pdf._textOptions;

    pdf.page.margins.top += headerHeight;
    pdf._wrapper = null;
    pdf._textOptions = null;
    pdf.save();
    pdf.image(logo, left, top, {fit:[55, 55]});
    pdf.font('Helvetica-Bold').fontSize(16).fillColor('#1946B8')
      .text('INTEGRA AGENCY', left + 68, top + 5, {lineBreak:false});
    pdf.font('Helvetica').fontSize(9).fillColor('#475569')
      .text('Jl. Ngagel Jaya Tengah No.73-77, Baratajaya,', left + 68, top + 28, {lineBreak:false})
      .text('Kec. Gubeng, Surabaya, Jawa Timur 60284', left + 68, top + 41, {lineBreak:false});
    pdf.moveTo(left, top + 63).lineTo(pdf.page.width - right, top + 63)
      .lineWidth(1).strokeColor('#1946B8').stroke();
    pdf.restore();

    pdf._font = font;
    pdf._fontSize = fontSize;
    pdf._fillColor = fillColor;
    pdf._wrapper = wrapper;
    pdf._textOptions = textOptions;
    pdf.x = left;
    pdf.y = pdf.page.margins.top;
  }

  drawHeader();
  pdf.on('pageAdded', drawHeader);
}

module.exports = {addPdfLetterhead};
