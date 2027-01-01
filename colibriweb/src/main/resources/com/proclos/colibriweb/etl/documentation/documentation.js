// ETL project documentation: zoom of the flow graphs (fit to the frame's width, or a factor of the graph's size).
(function () {
	function zoom(figure, value) {
		var svg = figure.querySelector('.frame svg');
		var width = parseFloat(figure.getAttribute('data-width'));
		var height = parseFloat(figure.getAttribute('data-height'));
		if (!svg || !width || !height) {
			return;
		}
		var factor = value === 'fit' ? Math.min(1, (figure.querySelector('.frame').clientWidth - 10) / width) : parseFloat(value);
		svg.setAttribute('width', Math.round(width * factor));
		svg.setAttribute('height', Math.round(height * factor));
		figure.querySelectorAll('.zoom button').forEach(function (b) {
			b.classList.toggle('active', b.getAttribute('data-zoom') === value);
		});
	}
	document.querySelectorAll('figure.graph').forEach(function (figure) {
		figure.querySelectorAll('.zoom button').forEach(function (b) {
			b.addEventListener('click', function () {
				zoom(figure, b.getAttribute('data-zoom'));
			});
		});
		zoom(figure, 'fit');
	});
})();
